package com.shale.server.controller;

import com.shale.contracts.DirectoryRanking;
import com.shale.contracts.SuggestionBounds;
import java.util.*;
import java.util.function.*;
import java.time.Duration;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Short-lived ordering index, never a source of authorization or display data. */
final class DirectorySearchCache {
    private static final int MAX_KEYS=32768, MAX_TOTAL=131072, MAX_ENTRIES=256;
    private static final long TTL=Duration.ofMinutes(2).toNanos();
    record Scope(int tenant,int actor,boolean admin,long revision,String text) {}
    private record Key(Scope scope,String provider) {}
    private record Index(long created,long[] ids) {}
    private record Rank(int score,String name,String id) {}
    private static final Comparator<Rank> ORDER=Comparator.comparingInt(Rank::score).reversed()
            .thenComparing(Rank::name,String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Rank::id,String.CASE_INSENSITIVE_ORDER);
    private final LinkedHashMap<Key,Index> cache=new LinkedHashMap<>(16,.75f,true);
    private int retained;

    private synchronized Index lookup(Key key) {
        var entry=cache.get(key);
        if(entry!=null && System.nanoTime()-entry.created()<TTL)return entry;
        if(entry!=null) retained-=cache.remove(key).ids().length;
        return null;
    }

    private synchronized void put(Key key,Index index) {
        var old=cache.put(key,index);
        retained+=index.ids().length-(old==null?0:old.ids().length);
        while(cache.size()>MAX_ENTRIES || retained>MAX_TOTAL)
            retained-=cache.pollFirstEntry().getValue().ids().length;
    }

    <T> List<T> page(Scope scope,String provider,int offset,Function<SuggestionBounds,List<T>> load,
                     ToIntFunction<T> score,Function<T,String> name,Function<T,String> id) {
        var key=new Key(scope,provider);
        Index index=lookup(key);
        if(index==null) {
            var order=new ArrayList<Rank>();
            long last=0;
            int chars=0;
            for(;;) {
                var rows=load.apply(SuggestionBounds.scan(last));
                for(var row:rows) {
                    String identity=id.apply(row);
                    long next=Long.parseLong(identity);
                    if(next<=last) throw new ResponseStatusException(HttpStatus.PRECONDITION_FAILED);
                    last=next;
                    String display=DirectoryRanking.safeDisplayName(name.apply(row));
                    chars+=display.length();
                    if(order.size()>=MAX_KEYS || chars>2_000_000)
                        throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
                    order.add(new Rank(score.applyAsInt(row),display,identity));
                }
                if(rows.size()<500) {
                    if(order.size()<=5 && offset==0) {
                        put(key,new Index(System.nanoTime(),order.stream().sorted(ORDER).mapToLong(r->Long.parseLong(r.id())).toArray()));
                        return DirectoryRanking.sortResults(rows,score,name,id);
                    }
                    break;
                }
            }
            order.sort(ORDER);
            index=new Index(System.nanoTime(),order.stream().mapToLong(r->Long.parseLong(r.id())).toArray());
            put(key,index);
        }
        if(offset>=index.ids().length)return List.of();
        var requested=Arrays.stream(index.ids(),offset,Math.min(offset+5,index.ids().length)).boxed().toList();
        var rows=load.apply(SuggestionBounds.hydrate(requested));
        var found=new HashMap<Long,T>();
        for(var row:rows)found.put(Long.valueOf(id.apply(row)),row);
        if(found.size()!=requested.size() || !found.keySet().containsAll(requested))
            throw new ResponseStatusException(HttpStatus.PRECONDITION_FAILED);
        return requested.stream().map(found::get).toList();
    }
}
