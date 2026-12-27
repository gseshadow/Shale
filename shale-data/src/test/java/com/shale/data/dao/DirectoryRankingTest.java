package com.shale.data.dao;

import com.shale.contracts.*;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DirectoryRankingTest {
    @Test void rankBeforePagingWithLegacyWeightsAndStableTieBreaks() {
        var input=new ArrayList<String>();
        for(int i=0;i<204;i++) input.add("xfinley"+i);
        input.addAll(List.of("Dr Finley", "Finley West", "Finley", "Finley East"));
        var q=DirectoryRanking.SearchQuery.from(" FINLEY ");
        var expected=DirectoryRanking.sortResults(input,
                n -> DirectoryRanking.weightedTextScore(q,n,500), n -> n, n -> n);
        assertEquals(List.of("Finley","Finley East","Finley West","Dr Finley"),expected.subList(0,4));
        var actual=new ArrayList<String>();
        for (int i=0;i<input.size();i+=4) {
            List<String> page=DirectoryRanking.ranked(i,
                b -> input.subList(b.offset(),Math.min(input.size(),b.offset()+b.limit())),
                n -> DirectoryRanking.weightedTextScore(q,n,500),n -> n,n -> n);
            actual.addAll(page.stream().limit(4).toList());
        }
        assertEquals(expected,actual);
        assertEquals(350,DirectoryRanking.scorePhoneMatch("1234","(12) 34"));
        assertEquals(400,DirectoryRanking.scoreTextMatch("two words","Two Words"));
    }
}
