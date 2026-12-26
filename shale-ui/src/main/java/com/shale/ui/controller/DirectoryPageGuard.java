package com.shale.ui.controller;

import java.util.HashSet;
import java.util.List;
import java.util.function.ToIntFunction;

/** Reject inconsistent append operations instead of merging two shifting result sets. */
final class DirectoryPageGuard {
    private DirectoryPageGuard() {}

    static <T> boolean consistent(List<T> prior, long oldTotal, List<T> page, long total,
                                  int number, int size, ToIntFunction<T> identity) {
        if (number>0 && oldTotal!=total) return false;
        if (prior.size()!=(long)number*size || total<prior.size()) return false;
        if (page.size()!=Math.min(size,total-prior.size())) return false;
        var ids=new HashSet<Integer>();
        for(T row:prior) if(!ids.add(identity.applyAsInt(row))) return false;
        for(T row:page) if(!ids.add(identity.applyAsInt(row))) return false;
        return true;
    }
}
