package com.shale.contracts;

import com.shale.core.model.Organization;
import com.shale.core.service.ContactNamePresentation;
import java.util.*;
import java.util.function.*;

/** One ordering contract for both full-search implementations. Suggestions remain independent. */
public final class DirectoryRanking {
    private DirectoryRanking() {}

    // The DAO candidate order is not the relevance order. Keep only the best through
    // the requested page plus one lookahead while fetching bounded SQL batches.
    public static <T> List<T> ranked(int offset, Function<SuggestionBounds,List<T>> load,
            ToIntFunction<T> score, Function<T,String> name, Function<T,String> identity) {
        if (offset<0 || offset>1_000_000) throw new IllegalArgumentException();
        var comparator=order(score,name,identity);
        var best=new PriorityQueue<T>(comparator.reversed());
        for (int start=0;;start+=100) {
            var candidates=load.apply(new SuggestionBounds(100,null,start));
            for (T item:candidates) {
                best.offer(item);
                if (best.size()>offset+5) best.remove();
            }
            if (candidates.size()<100) break;
        }
        return best.stream().sorted(comparator).skip(offset).toList();
    }

	private static final int TEXT_EXACT_SCORE = 400;
	private static final int TEXT_STARTS_WITH_SCORE = 300;
	private static final int TEXT_WORD_BOUNDARY_SCORE = 200;
	private static final int TEXT_CONTAINS_SCORE = 100;

	private static final int PHONE_EXACT_SCORE = 350;
	private static final int PHONE_STARTS_WITH_SCORE = 250;
	private static final int PHONE_CONTAINS_SCORE = 150;

	public static final int CASE_NAME_WEIGHT = 500;
	private static final int CONTACT_FULL_NAME_WEIGHT = 500;
	private static final int CONTACT_NAME_PART_WEIGHT = 470;
	private static final int CONTACT_EMAIL_WEIGHT = 250;
	private static final int CONTACT_PHONE_WEIGHT = 225;
	private static final int ORGANIZATION_NAME_WEIGHT = 500;
	private static final int ORGANIZATION_EMAIL_WEIGHT = 240;
	private static final int ORGANIZATION_PHONE_WEIGHT = 220;
	private static final int USER_FULL_NAME_WEIGHT = 500;
	private static final int USER_NAME_PART_WEIGHT = 470;
	private static final int USER_EMAIL_WEIGHT = 250;
	private static final int USER_PHONE_WEIGHT = 225;
	public static ContactRecords.DirectoryContactRow credentialAware(ContactRecords.DirectoryContactRow row) {
		return new ContactRecords.DirectoryContactRow(row.id(), row.firstName(), row.lastName(),
				ContactNamePresentation.effectiveDisplayNameFromAbbreviations(row.displayName(), row.credentialAbbreviations()),
				row.email(), row.phone(), row.credentialAbbreviations(), row.classifications());
	}

	public static int scoreCase(CaseSummaryRecords.SearchCaseRow row, SearchQuery query) {
		return weightedTextScore(query, row == null ? null : row.summary().caseName(), CASE_NAME_WEIGHT);
	}

	public static int scoreDeletedCase(CaseSummaryRecords.DeletedCaseRow row, SearchQuery query) {
		return weightedTextScore(query, row == null ? null : row.summary().caseName(), CASE_NAME_WEIGHT);
	}

	public static int scoreContact(ContactRecords.DirectoryContactRow row, SearchQuery query) {
		if (row == null) {
			return 0;
		}
		String fullName = preferCombinedName(row.firstName(), row.lastName(), row.displayName());
		return maxScore(
				weightedTextScore(query, fullName, CONTACT_FULL_NAME_WEIGHT),
				weightedTextScore(query, row.firstName(), CONTACT_NAME_PART_WEIGHT),
				weightedTextScore(query, row.lastName(), CONTACT_NAME_PART_WEIGHT),
				weightedTextScore(query, row.email(), CONTACT_EMAIL_WEIGHT),
				weightedPhoneScore(query, row.phone(), CONTACT_PHONE_WEIGHT));
	}

	public static int scoreOrganization(Organization organization, SearchQuery query) {
		if (organization == null) {
			return 0;
		}
		return maxScore(
				weightedTextScore(query, organization.getName(), ORGANIZATION_NAME_WEIGHT),
				weightedTextScore(query, organization.getEmail(), ORGANIZATION_EMAIL_WEIGHT),
				weightedPhoneScore(query, organization.getPhone(), ORGANIZATION_PHONE_WEIGHT),
				weightedPhoneScore(query, organization.getFax(), ORGANIZATION_PHONE_WEIGHT));
	}

	public static int scoreUser(UserRecords.DirectoryUserRow row, SearchQuery query) {
		if (row == null) {
			return 0;
		}
		String fullName = preferCombinedName(row.firstName(), row.lastName(), row.displayName());
		return maxScore(
				weightedTextScore(query, fullName, USER_FULL_NAME_WEIGHT),
				weightedTextScore(query, row.firstName(), USER_NAME_PART_WEIGHT),
				weightedTextScore(query, row.lastName(), USER_NAME_PART_WEIGHT),
				weightedTextScore(query, row.email(), USER_EMAIL_WEIGHT),
				weightedPhoneScore(query, row.phone(), USER_PHONE_WEIGHT));
	}

	public static int weightedTextScore(SearchQuery query, String candidate, int fieldWeight) {
		int matchScore = scoreTextMatch(query.normalizedText(), candidate);
		return matchScore <= 0 ? 0 : fieldWeight + matchScore;
	}

	private static int weightedPhoneScore(SearchQuery query, String candidate, int fieldWeight) {
		int matchScore = scorePhoneMatch(query.normalizedPhoneDigits(), candidate);
		return matchScore <= 0 ? 0 : fieldWeight + matchScore;
	}

	static String normalizeText(String value) {
		if (value == null) {
			return "";
		}
		return value.trim().toLowerCase(Locale.ROOT);
	}

	static String normalizePhoneDigits(String value) {
		if (value == null) {
			return "";
		}
		StringBuilder digits = new StringBuilder();
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			if (Character.isDigit(c)) {
				digits.append(c);
			}
		}
		return digits.toString();
	}

	public static int scoreTextMatch(String normalizedQuery, String candidate) {
		String normalizedCandidate = normalizeText(candidate);
		if (normalizedQuery == null || normalizedQuery.isBlank() || normalizedCandidate.isBlank()) {
			return 0;
		}
		if (normalizedCandidate.equals(normalizedQuery)) {
			return TEXT_EXACT_SCORE;
		}
		if (normalizedCandidate.startsWith(normalizedQuery)) {
			return TEXT_STARTS_WITH_SCORE;
		}
		if (hasWordBoundaryStartsWith(normalizedCandidate, normalizedQuery)) {
			return TEXT_WORD_BOUNDARY_SCORE;
		}
		if (normalizedCandidate.contains(normalizedQuery)) {
			return TEXT_CONTAINS_SCORE;
		}
		return 0;
	}

	public static int scorePhoneMatch(String normalizedPhoneQuery, String candidate) {
		String normalizedCandidate = normalizePhoneDigits(candidate);
		if (normalizedPhoneQuery == null || normalizedPhoneQuery.isBlank() || normalizedCandidate.isBlank()) {
			return 0;
		}
		if (normalizedCandidate.equals(normalizedPhoneQuery)) {
			return PHONE_EXACT_SCORE;
		}
		if (normalizedCandidate.startsWith(normalizedPhoneQuery)) {
			return PHONE_STARTS_WITH_SCORE;
		}
		if (normalizedCandidate.contains(normalizedPhoneQuery)) {
			return PHONE_CONTAINS_SCORE;
		}
		return 0;
	}

	private static boolean hasWordBoundaryStartsWith(String normalizedCandidate, String normalizedQuery) {
		if (normalizedCandidate.isBlank() || normalizedQuery.isBlank()) {
			return false;
		}
		String[] tokens = normalizedCandidate.split("[^a-z0-9]+");
		for (String token : tokens) {
			if (!token.isBlank() && token.startsWith(normalizedQuery)) {
				return true;
			}
		}
		return false;
	}

	public static <T> List<T> sortResults(List<T> items,
			ToIntFunction<T> scorer,
			Function<T, String> displayName,
			Function<T, String> stableId) {
		return items.stream().filter(Objects::nonNull).sorted(order(scorer, displayName, stableId)).toList();
	}

	private static <T> Comparator<T> order(ToIntFunction<T> scorer, Function<T,String> displayName, Function<T,String> stableId) {
		return Comparator
				.<T>comparingInt(item -> scorer.applyAsInt(item))
				.reversed()
				.thenComparing(item -> safeDisplayName(displayName.apply(item)), String.CASE_INSENSITIVE_ORDER)
				.thenComparing(item -> Objects.requireNonNullElse(stableId.apply(item), ""), String.CASE_INSENSITIVE_ORDER);
	}

	public static String safeDisplayName(String value) {
		String normalized = value == null ? "" : value.trim();
		return normalized.isBlank() ? "~" : normalized;
	}

	private static String preferCombinedName(String firstName, String lastName, String fallback) {
		String first = firstName == null ? "" : firstName.trim();
		String last = lastName == null ? "" : lastName.trim();
		String combined = (first + " " + last).trim();
		return combined.isBlank() ? fallback : combined;
	}

	private static int maxScore(int... scores) {
		int best = 0;
		for (int score : scores) {
			if (score > best) {
				best = score;
			}
		}
		return best;
	}

	public record SearchQuery(String rawQuery, String normalizedText, String normalizedPhoneDigits) {
		public static SearchQuery from(String query) {
			String raw = query == null ? "" : query.trim();
			return new SearchQuery(raw, normalizeText(raw), normalizePhoneDigits(raw));
		}
	}

}
