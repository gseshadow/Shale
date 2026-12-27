package com.shale.contracts;

import com.shale.core.dto.*;
import java.time.*;
import java.util.*;

public interface MaterialRequestRecords {
    public record MaterialRequestFollowUpNotificationCandidate(long requestId,int shaleClientId,long caseId,String title,Integer assignedToUserId,Integer requestedByUserId,LocalDateTime nextFollowUpAt,Integer followUpIntervalDays){public Set<Integer> recipientUserIds(){return responsibleUsers(requestedByUserId,assignedToUserId);}}

    public record MaterialRequestDueNotificationCandidate(long requestId,int shaleClientId,long caseId,String title,Integer assignedToUserId,Integer requestedByUserId,LocalDate dueAt,String statusSystemKey){
        public Set<Integer> recipientUserIds(){return responsibleUsers(requestedByUserId,assignedToUserId);}
    }

    List<MaterialRequestDueNotificationCandidate> listDueNotificationCandidates(int tenant, LocalDate today);

    List<MaterialRequestFollowUpNotificationCandidate> listFollowUpNotificationCandidates(int tenant,LocalDateTime now);
    private static Set<Integer> responsibleUsers(Integer requestedBy,Integer assignedTo){LinkedHashSet<Integer> users=new LinkedHashSet<>();if(requestedBy!=null&&requestedBy>0)users.add(requestedBy);if(assignedTo!=null&&assignedTo>0)users.add(assignedTo);return Collections.unmodifiableSet(users);}
}
