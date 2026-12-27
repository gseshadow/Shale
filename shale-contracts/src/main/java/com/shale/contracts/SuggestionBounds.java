package com.shale.contracts;

import java.util.List;

public record SuggestionBounds(int limit, Long entityId, int offset, Long after, List<Long> identities) {
    public SuggestionBounds(int limit,Long entityId,int offset){this(limit,entityId,offset,null,List.of());}
    public static SuggestionBounds scan(long after){return new SuggestionBounds(500,null,0,after,List.of());}
    public static SuggestionBounds hydrate(List<Long> ids){return new SuggestionBounds(5,null,0,null,ids);}
    public SuggestionBounds(int limit, Long entityId) { this(limit, entityId, 0); }
    public SuggestionBounds(int limit) { this(limit, null); }
    public SuggestionBounds {
        identities=List.copyOf(identities);
        if(identities.size()>5 || identities.stream().anyMatch(id -> id<=0)
                || (!identities.isEmpty() && (limit!=5 || offset!=0 || entityId!=null || after!=null)))
            throw new IllegalArgumentException("Invalid hydration keys");
        if(after!=null && (after<0 || limit!=500 || entityId!=null || offset!=0))
            throw new IllegalArgumentException("Invalid scan");
        if (offset < 0 || offset > 1_000_000) throw new IllegalArgumentException("Invalid search offset");
        if (after==null && (limit < 1 || (limit > 5 && (limit != 100 || entityId != null)))) throw new IllegalArgumentException("Expected suggestion limit 1..5 or full search batch of 100");
        if (entityId != null && entityId <= 0) throw new IllegalArgumentException("Invalid entity identity");
    }

}
