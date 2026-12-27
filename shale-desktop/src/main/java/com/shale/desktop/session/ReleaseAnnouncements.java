package com.shale.desktop.session;

import com.shale.core.dto.*;
import com.shale.core.model.*;
import com.shale.core.service.ApplicationReleaseReadServicePort;
import com.shale.core.service.UserReleaseStateServicePort;
import java.time.Instant;
import java.util.*;

/** Owned by one authenticated coordinator. The published catalog already embeds active items. */
public final class ReleaseAnnouncements implements ApplicationReleaseReadServicePort, UserReleaseStateServicePort {
    private static final String STATE = "/api/workspace/release-state";
    private final ApiSession session;
    private final Map<Long, List<ApplicationReleaseItemView>> items = new HashMap<>();

    public ReleaseAnnouncements(ApiSession session) {
        this.session = Objects.requireNonNull(session);
    }

    private record State(UserReleaseStateView current) {}
    private record Acknowledgment(long releaseId, byte[] expectedRowVersion) {}
    private record Release(long id, String version, ReleaseChannel channel, Instant publishedAt,
                           String summary, List<Item> items) {}
    private record Item(long id, int sortOrder, ReleaseItemType type, String title, String body, String resourceUrl) {}

    public Optional<UserReleaseStateView> findCurrent(int tenant, int user, ClientType type, ReleaseChannel channel) {
        return Optional.ofNullable(session.announcement(STATE, null, State.class).current());
    }

    public UserReleaseStateView acknowledge(int tenant, int user, ClientType type, ReleaseChannel channel,
                                            long releaseId, byte[] expected) {
        return session.announcement(STATE, new Acknowledgment(releaseId, expected), State.class).current();
    }

    public List<ApplicationReleaseView> listPublishedReleasesAfter(ReleaseChannel channel, SemanticVersion lower) {
        var catalog = session.announcement("/api/application-releases?channel=" + channel + "&after=" + lower,
                null, Release[].class);
        items.clear();
        var results = new ArrayList<ApplicationReleaseView>();
        for (var release : catalog) {
            items.put(release.id(), release.items().stream().map(item -> new ApplicationReleaseItemView(
                    item.id(), release.id(), item.sortOrder(), item.type(), item.title(), item.body(),
                    item.resourceUrl(), true)).toList());
            results.add(new ApplicationReleaseView(release.id(), SemanticVersion.parse(release.version()),
                    release.channel(), PublicationStatus.PUBLISHED, release.publishedAt(), release.summary(), null));
        }
        return results;
    }

    public List<ApplicationReleaseItemView> listReleaseItems(long id) {
        return items.getOrDefault(id, List.of());
    }

    public Optional<ApplicationPolicyView> findCurrentPolicy(ReleaseChannel channel) {
        throw new UnsupportedOperationException("Update enforcement belongs to ApiSession.policy");
    }
}
