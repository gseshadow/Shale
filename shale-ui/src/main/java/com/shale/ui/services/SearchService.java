package com.shale.ui.services;

import com.shale.contracts.*;

import com.shale.core.model.Organization;
import static com.shale.contracts.DirectoryRanking.*;
import com.shale.contracts.CaseRecords;
import com.shale.contracts.CaseSummaryRecords;
import com.shale.contracts.ContactRecords;
import com.shale.contracts.OrganizationRows;
import com.shale.contracts.UserRecords;
import com.shale.contracts.TaskRecords;
import com.shale.contracts.CalendarEventRecords;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;


public final class SearchService {

	private static final Logger LOG = LoggerFactory.getLogger(SearchService.class);

	private final CaseRecords caseDao;
	private final CaseSummaryRecords caseSummaryDao;
	private final ContactRecords contactDao;
	private final OrganizationRows organizationDao;
	private final UserRecords userDao;
	private final TaskRecords taskDao;
	private final CalendarEventRecords calendarEventDao;
	private final com.shale.contracts.SuggestionRecords suggestionDao;

	public SearchService(CaseRecords caseDao, CaseSummaryRecords caseSummaryDao, ContactRecords contactDao, OrganizationRows organizationDao, UserRecords userDao, TaskRecords taskDao, CalendarEventRecords calendarEventDao, com.shale.contracts.SuggestionRecords suggestionDao) {
		this.caseDao = Objects.requireNonNull(caseDao, "caseDao");
		this.caseSummaryDao = Objects.requireNonNull(caseSummaryDao, "caseSummaryDao");
		this.contactDao = Objects.requireNonNull(contactDao, "contactDao");
		this.organizationDao = Objects.requireNonNull(organizationDao, "organizationDao");
		this.userDao = Objects.requireNonNull(userDao, "userDao");
		this.taskDao = Objects.requireNonNull(taskDao, "taskDao");
		this.calendarEventDao = Objects.requireNonNull(calendarEventDao, "calendarEventDao");
		this.suggestionDao = Objects.requireNonNull(suggestionDao, "suggestionDao");
	}

	public SearchResults searchAll(int shaleClientId, Integer currentUserId, String query, boolean includeDeletedCases) {
		SearchQuery searchQuery = SearchQuery.from(query);
		if (searchQuery.normalizedText().isBlank()) {
			return SearchResults.empty(searchQuery.rawQuery());
		}
		LOG.info("Global search start userId={} shaleClientId={} providers={}", currentUserId, shaleClientId, "cases,deletedCases,contacts,organizations,users,tasks,calendarEvents");
		List<ProviderFailure> failures = new java.util.ArrayList<>();
		List<CaseSummaryRecords.SearchCaseRow> cases = provider("cases", failures, () -> sortResults(caseSummaryDao.searchActiveByName(shaleClientId, searchQuery.rawQuery()), row -> scoreCase(row, searchQuery), row -> row.summary().caseName(), row -> Long.toString(row.summary().caseId())));
		List<CaseSummaryRecords.DeletedCaseRow> deletedCases = includeDeletedCases ? provider("deletedCases", failures, () -> sortResults(caseSummaryDao.searchDeletedByName(shaleClientId, searchQuery.rawQuery()), row -> scoreDeletedCase(row, searchQuery), row -> row.summary().caseName(), row -> Long.toString(row.summary().caseId()))) : List.of();
		List<ContactRecords.DirectoryContactRow> contacts = provider("contacts", failures, () -> sortResults(contactDao.searchContacts(shaleClientId, searchQuery.rawQuery()).stream().map(SearchService::credentialAware).toList(), row -> scoreContact(row, searchQuery), ContactRecords.DirectoryContactRow::displayName, row -> Integer.toString(row.id())));
		List<Organization> organizations = provider("organizations", failures, () -> sortResults(organizationDao.searchOrganizations(searchQuery.rawQuery()), row -> scoreOrganization(row, searchQuery), Organization::getName, row -> Integer.toString(Objects.requireNonNullElse(row.getId(), 0))));
		List<UserRecords.DirectoryUserRow> users = provider("users", failures, () -> sortResults(userDao.searchUsers(shaleClientId, searchQuery.rawQuery()), row -> scoreUser(row, searchQuery), UserRecords.DirectoryUserRow::displayName, row -> Integer.toString(row.id())));
		List<TaskRecords.GlobalSearchTaskRow> tasks = provider("tasks", failures, () -> sortResults(taskDao.searchTasks(shaleClientId, searchQuery.rawQuery()), row -> weightedTextScore(searchQuery, row.title(), CASE_NAME_WEIGHT), TaskRecords.GlobalSearchTaskRow::title, row -> Long.toString(row.taskId())));
		List<Long> cardCaseIds = java.util.stream.Stream.of(cases.stream().map(row -> row.summary().caseId()),
				deletedCases.stream().map(row -> row.summary().caseId()), tasks.stream().map(TaskRecords.GlobalSearchTaskRow::caseId).filter(id -> id > 0))
				.flatMap(java.util.function.Function.identity()).distinct().toList();
		Map<Long,List<com.shale.core.dto.SelectedCaseDateOccurrenceDto>> caseCardDates = providerMap("caseCardDates", failures,
				() -> caseSummaryDao.resolveCardDates(cardCaseIds, shaleClientId, Objects.requireNonNull(currentUserId)));
		List<CalendarEventRecords.GlobalSearchCalendarEventRow> calendarEvents = provider("calendarEvents", failures, () -> sortResults(calendarEventDao.searchCalendarEvents(shaleClientId, searchQuery.rawQuery()), row -> weightedTextScore(searchQuery, row.title(), CASE_NAME_WEIGHT), CalendarEventRecords.GlobalSearchCalendarEventRow::title, row -> Integer.toString(row.calendarEventId())));
		return new SearchResults(searchQuery.rawQuery(), cases, deletedCases, caseCardDates, contacts, organizations, users, tasks, calendarEvents, failures);
	}

    public enum SuggestionType {
        CASE("Cases"), CONTACT("Contacts"), ORGANIZATION("Organizations"), USER("Users"),
        TASK("Tasks"), CALENDAR_EVENT("Calendar Events"), DELETED_CASE("Deleted Cases");
        private final String label;
        SuggestionType(String label) { this.label = label; }
        public String label() { return label; }
    }

    public record Suggestion(SuggestionType type, long id, String name, String detail, int matchRank) { }
    public record Suggestions(List<Suggestion> rows, boolean failed) {
        public Suggestions { rows = List.copyOf(rows); }
    }
    public static final int SUGGESTIONS_PER_CATEGORY = 3;
    public static final int SUGGESTIONS_TOTAL = 18;

    /** Suggestions have their own narrow query path; full search keeps its broader DAO reads. */
    public Suggestions suggest(int tenant, String query, boolean includeDeleted,
            java.util.function.BooleanSupplier current) {
        return suggest(tenant, query, includeDeleted, current, ignored -> { });
    }

    public Suggestions suggest(int tenant, String query, boolean includeDeleted,
            java.util.function.BooleanSupplier current, java.util.function.Consumer<Runnable> cancellation) {
        long started = com.shale.core.util.PerformanceLogging.start();
        var result = suggestionDao.search(tenant, query, includeDeleted, SUGGESTIONS_PER_CATEGORY, SUGGESTIONS_TOTAL,
                null, null, current, cancellation);
        var rows = orderSuggestions(result.rows().stream().map(SearchService::suggestionRow).toList(),
                SUGGESTIONS_PER_CATEGORY, SUGGESTIONS_TOTAL);
        com.shale.contracts.SearchPerformance.log(LOG, "suggestions_total", 0, "all", rows.size(),
                com.shale.core.util.PerformanceLogging.elapsedMs(started));
        return new Suggestions(rows, result.failed());
    }

    /** Recheck the selected ID with exactly the same identifying fields and visibility rules. */
    public boolean suggestionAvailable(int tenant, String query, Suggestion row, boolean includeDeleted) {
        if (row.type() == SuggestionType.DELETED_CASE && !includeDeleted) return false;
        return !suggestionDao.search(tenant, query, includeDeleted, 1, 1,
                com.shale.contracts.SuggestionRecords.Category.valueOf(row.type().name()), row.id(),
                () -> true, ignored -> { }).rows().isEmpty();
    }

    public static Suggestion suggestionRow(com.shale.contracts.SuggestionRecords.Row row) {
        return new Suggestion(SuggestionType.valueOf(row.category().name()), row.id(), safeText(row.name()),
                details(row.detail(), "#" + row.id()), row.rank());
    }

    static List<Suggestion> orderSuggestions(List<Suggestion> rows, int perCategory, int total) {
        var counts = new java.util.EnumMap<SuggestionType, Integer>(SuggestionType.class);
        return rows.stream().sorted(Comparator.comparing(Suggestion::type).thenComparingInt(Suggestion::matchRank)
            .thenComparing(Suggestion::name, String.CASE_INSENSITIVE_ORDER).thenComparingLong(Suggestion::id))
            .filter(row -> counts.merge(row.type(), 1, Integer::sum) <= perCategory).limit(total).toList();
    }

    private static String safeText(String text) { return text == null ? "" : text.trim(); }
    private static String details(String... values) {
        return java.util.Arrays.stream(values).map(SearchService::safeText).filter(v -> !v.isBlank())
            .collect(java.util.stream.Collectors.joining(" · "));
    }

	private static <K,V> Map<K,V> providerMap(String provider, List<ProviderFailure> failures, java.util.function.Supplier<Map<K,V>> loader) {
		try { return Map.copyOf(loader.get()); }
		catch (RuntimeException ex) { failures.add(new ProviderFailure(provider, ex.getClass().getName(), ex.getMessage())); return Map.of(); }
	}

    public static ContactRecords.DirectoryContactRow credentialAware(ContactRecords.DirectoryContactRow row) {
        return com.shale.contracts.DirectoryRanking.credentialAware(row);
    }

	private static <T> List<T> provider(String provider, List<ProviderFailure> failures, java.util.function.Supplier<List<T>> loader) {
		try {
			LOG.info("Global search provider start provider={}", provider);
			List<T> rows = loader.get();
			LOG.info("Global search provider done provider={} rows={}", provider, rows == null ? 0 : rows.size());
			return rows == null ? List.of() : rows;
		} catch (RuntimeException ex) {
			LOG.error("Global search provider failed provider={} exceptionClass={} message={}", provider, ex.getClass().getName(), ex.getMessage(), ex);
			failures.add(new ProviderFailure(provider, ex.getClass().getName(), ex.getMessage()));
			return List.of();
		}
	}

	public record SearchResults(
			String query,
			List<CaseSummaryRecords.SearchCaseRow> cases,
			List<CaseSummaryRecords.DeletedCaseRow> deletedCases,
			Map<Long,List<com.shale.core.dto.SelectedCaseDateOccurrenceDto>> caseCardDates,
			List<ContactRecords.DirectoryContactRow> contacts,
			List<Organization> organizations,
			List<UserRecords.DirectoryUserRow> users,
			List<TaskRecords.GlobalSearchTaskRow> tasks,
			List<CalendarEventRecords.GlobalSearchCalendarEventRow> calendarEvents,
			List<ProviderFailure> failures) {
		public SearchResults {
			query = query == null ? "" : query;
			cases = List.copyOf(cases == null ? List.of() : cases);
			deletedCases = List.copyOf(deletedCases == null ? List.of() : deletedCases);
			caseCardDates = Map.copyOf(caseCardDates == null ? Map.of() : caseCardDates);
			contacts = List.copyOf(contacts == null ? List.of() : contacts);
			organizations = List.copyOf(organizations == null ? List.of() : organizations);
			users = List.copyOf(users == null ? List.of() : users);
			tasks = List.copyOf(tasks == null ? List.of() : tasks);
			calendarEvents = List.copyOf(calendarEvents == null ? List.of() : calendarEvents);
			failures = List.copyOf(failures == null ? List.of() : failures);
		}

		public boolean hasFailures() { return !failures.isEmpty(); }
		public boolean hasAnyResults() { return !(cases.isEmpty() && deletedCases.isEmpty() && contacts.isEmpty() && organizations.isEmpty() && users.isEmpty() && tasks.isEmpty() && calendarEvents.isEmpty()); }

		public static SearchResults empty(String query) {
			return new SearchResults(query, List.of(), List.of(), Map.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
		}
	}
	public record ProviderFailure(String provider, String exceptionClass, String message) { }
}
