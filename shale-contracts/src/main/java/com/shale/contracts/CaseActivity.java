package com.shale.contracts;

import com.shale.core.dto.*;
import java.time.*;
import java.util.*;

/** Transport for the desktop only. Leave the installed-client CaseUpdateDto JSON unchanged. */
public final class CaseActivity {
    private CaseActivity() {}

    public interface Remote {
        com.shale.core.service.CaseServicePort updates();
        List<CaseTimelineEventDto> timeline(int caseId);
    }

    public record Filter(long caseId, String text, CaseUpdateQuery.Sort sort, LocalDate from,
                         LocalDate through, Set<Integer> authorUserIds, CaseUpdateQuery.Visibility visibility,
                         CaseUpdateQuery.Cursor after, int pageSize, String dateZone) {
        public Filter(CaseUpdateQuery q) {
            this(q.caseId(),q.text(),q.sort(),q.from(),q.through(),q.authorUserIds(),
                    q.visibility(),q.after(),q.pageSize(),q.dateZone().getId());
        }

        public CaseUpdateQuery query(int tenant, int actor) {
            try {
                return new CaseUpdateQuery(caseId,tenant,actor,text,sort,from,through,authorUserIds,
                        visibility,after,pageSize,ZoneId.of(Objects.requireNonNullElse(dateZone,"UTC")));
            } catch(DateTimeException invalid) {
                throw new IllegalArgumentException("Invalid display zone");
            }
        }
    }

    public record Note(long id, long caseId, String noteText, LocalDateTime createdAt, LocalDateTime updatedAt,
                       Integer createdByUserId, String createdByDisplayName, byte[] rowVersion, boolean deleted) {
        public Note(CaseUpdateDto row) {
            this(row.getId(),row.getCaseId(),row.getNoteText(),row.getCreatedAt(),row.getUpdatedAt(),
                    row.getCreatedByUserId(),row.getCreatedByDisplayName(),row.rowVersion(),row.deleted());
        }
        public CaseUpdateDto dto() {
            return new CaseUpdateDto(id,caseId,noteText,createdAt,updatedAt,createdByUserId,
                    createdByDisplayName,rowVersion,deleted);
        }
    }

    public record Page(List<Note> items, CaseUpdateQuery.Cursor next) {
        public Page(CaseUpdatePage page) {
            this(page.items().stream().map(Note::new).toList(),page.next());
        }
        public CaseUpdatePage dto() {
            return new CaseUpdatePage(items.stream().map(Note::dto).toList(),next);
        }
    }
    public record Authors(List<CaseUpdateAuthorDto> items) {}
    public record Timeline(List<CaseTimelineEventDto> items) {}
}
