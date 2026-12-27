package com.shale.server.controller;

import com.shale.contracts.Directory;
import com.shale.contracts.SuggestionBounds;
import java.util.*;
import java.util.function.Function;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class DirectorySearchCacheTest {
    @Test void revisionRequiredEvenWithDistinctIdentitiesAndEqualTotals() {
        var cursor = new Directory.Cursor();
        assertThrows(Directory.Changed.class, () -> cursor.accept(1, "a"));
        cursor.accept(0, "a");
        cursor.accept(1, "a");
        assertThrows(Directory.Changed.class, () -> cursor.accept(2, "b"));
        assertThrows(Directory.Changed.class, () -> cursor.accept(0, null));
        cursor.accept(0, "b");
        cursor.accept(1, "b");
    }

    @Test void boundedScanAndFreshHydrationAreScoped() {
        var cache = new DirectorySearchCache();
        var scans = new ArrayList<Long>();
        Function<SuggestionBounds,List<Integer>> load = bounds -> {
            if (bounds.after() == null)
                return bounds.identities().reversed().stream().map(Long::intValue).toList();
            scans.add(bounds.after());
            return IntStream.rangeClosed(bounds.after().intValue()+1, 505)
                    .limit(bounds.limit()).boxed().toList();
        };
        var scope = new DirectorySearchCache.Scope(1,2,false,3,"query");
        assertEquals(List.of(505,504,503,502,501),
                cache.page(scope,"contact",0,load,i->i,i->"Name",Object::toString));
        assertEquals(List.of(501,500,499,498,497),
                cache.page(scope,"contact",4,load,i->i,i->"Name",Object::toString));
        assertEquals(List.of(0L,500L),scans);
        for (var other : List.of(new DirectorySearchCache.Scope(2,2,false,3,"query"),
                new DirectorySearchCache.Scope(1,3,false,3,"query"),
                new DirectorySearchCache.Scope(1,2,false,4,"query"))) {
            cache.page(other,"contact",0,load,i->i,i->"Name",Object::toString);
        }
        assertEquals(8,scans.size());
        assertThrows(ResponseStatusException.class, () ->
                cache.<Integer>page(scope,"contact",4,b->List.of(),i->i,i->"Name",Object::toString));
    }
}
