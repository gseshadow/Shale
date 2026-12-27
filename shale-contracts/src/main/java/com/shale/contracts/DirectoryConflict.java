package com.shale.contracts;

import java.util.List;

public interface DirectoryConflict {
    public static final class Linked extends IllegalStateException {
        private final List<Integer> cases;
        private final int tenant;
        private final int actor;

        public Linked(int tenant, int actor, List<Integer> cases) {
            super("This entry still has active case associations. Review them in Parties before deleting it.");
            this.tenant = tenant;
            this.actor = actor;
            this.cases = cases;
        }

        public List<Integer> visibleCases(Integer currentTenant, Integer currentActor) {
            return Integer.valueOf(tenant).equals(currentTenant) && Integer.valueOf(actor).equals(currentActor)
                    ? cases : List.of();
        }
    }
}
