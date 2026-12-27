package com.shale.contracts;

import java.util.Set;

public interface UserBoardLanePreferencesRecords {
    Set<String> listPinnedLaneKeys(int shaleClientId, int userId, String boardKey, String laneType);

    Set<String> listCollapsedLaneKeys(int shaleClientId, int userId, String boardKey, String laneType);

    void upsertLanePreference(
			int shaleClientId,
			int userId,
			String boardKey,
			String laneType,
			String laneKey,
			boolean isPinned,
			Integer sortIndex,
			Boolean isCollapsed,
			Integer updatedByUserId);
}
