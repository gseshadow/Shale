package com.shale.contracts;

import java.time.Instant;
import java.util.List;

public interface UserPreferencesRecords {
    public record PreferenceValue(String value, String valueType) {
	}

    public record UserPreferenceRow(
			long id,
			String preferenceKey,
			String preferenceValue,
			String valueType,
			Instant updatedAt,
			Integer updatedByUserId) {
	}

    List<UserPreferenceRow> listPreferencesForUser(int shaleClientId, int userId);

    void upsertPreference(
			int shaleClientId,
			int userId,
			String preferenceKey,
			String preferenceValue,
			String valueType,
			Integer updatedByUserId);
}
