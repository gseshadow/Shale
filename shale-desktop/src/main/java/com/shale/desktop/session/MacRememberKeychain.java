package com.shale.desktop.session;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;

/** Native Keychain calls keep the journal out of process arguments and temporary files. */
final class MacRememberKeychain {
    private static final byte[] SERVICE = "com.shale.desktop.remember".getBytes(StandardCharsets.UTF_8);
    private static final int NOT_FOUND = -25300;
    private static final Security API = Native.load("Security", Security.class);
    private static final CoreFoundation CF = Native.load("CoreFoundation", CoreFoundation.class);

    interface CoreFoundation extends Library { void CFRelease(Pointer item); }
    interface Security extends Library {
        int SecKeychainFindGenericPassword(Pointer chain, int sl, byte[] service, int al, byte[] account,
                IntByReference length, PointerByReference data, PointerByReference item);
        int SecKeychainAddGenericPassword(Pointer chain, int sl, byte[] service, int al, byte[] account,
                int length, byte[] data, PointerByReference item);
        int SecKeychainItemModifyAttributesAndData(Pointer item, Pointer attrs, int length, byte[] data);
        int SecKeychainItemDelete(Pointer item);
        int SecKeychainItemFreeContent(Pointer attrs, Pointer data);
    }

    static Optional<String> read(String name) {
        var length = new IntByReference();
        var data = new PointerByReference();
        byte[] account = name.getBytes(StandardCharsets.UTF_8);
        int status = API.SecKeychainFindGenericPassword(null, SERVICE.length, SERVICE, account.length,
                account, length, data, null);
        if (status == NOT_FOUND) return Optional.empty();
        requireSuccess(status);
        try {
            return Optional.of(new String(data.getValue().getByteArray(0, length.getValue()), StandardCharsets.US_ASCII));
        } finally {
            API.SecKeychainItemFreeContent(null, data.getValue());
        }
    }

    static void delete(String name) { write(name, null); }

    static void write(String name, String value) {
        byte[] account = name.getBytes(StandardCharsets.UTF_8);
        var item = new PointerByReference();
        int status = API.SecKeychainFindGenericPassword(null, SERVICE.length, SERVICE, account.length,
                account, null, null, item);
        byte[] data = value == null ? null : value.getBytes(StandardCharsets.US_ASCII);
        try {
            if (status == NOT_FOUND) {
                if (data != null) requireSuccess(API.SecKeychainAddGenericPassword(null, SERVICE.length,
                        SERVICE, account.length, account, data.length, data, null));
                return;
            }
            requireSuccess(status);
            if (data == null) requireSuccess(API.SecKeychainItemDelete(item.getValue()));
            else requireSuccess(API.SecKeychainItemModifyAttributesAndData(item.getValue(), null, data.length, data));
        } finally {
            if (item.getValue() != null) CF.CFRelease(item.getValue());
            if (data != null) Arrays.fill(data, (byte) 0);
        }
    }

    private static void requireSuccess(int status) {
        if (status != 0) throw new IllegalStateException("Keychain operation failed.");
    }
}
