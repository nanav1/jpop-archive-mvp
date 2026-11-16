package com.sisait.springbootmvp.service;


import jakarta.validation.constraints.Max;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class ArtistApiService {
    private final RestClient client = RestClient.builder()
            .baseUrl("https://musicbrainz.org/ws/2")
            .defaultHeader(
                    "User-Agent",
                    "JPOPARCIVE/0.1 (contect: lee9883t@naver.com)"
            )
            .build();

    private static final long REQUEST_INTERVAL_MS = 1_100L;
    private long lastRequestTime = 0L;

    private static final long CACHE_TTL_MS = 18_000_000L;

    private record CacheEntry(
            Map<?, ?> data,
            long expiresAt
    ){}

    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    private synchronized Map<?, ?> requestMusicBrainz(String path,
                                                      String paramName,
                                                      String paramValue,
                                                      int limit){

        int MaxAttempts = 3;

        for(int attempt = 1 ; attempt <= MaxAttempts; attempt++){

            long now = System.currentTimeMillis();
            long elapsed = now - lastRequestTime;
            long waitTime = REQUEST_INTERVAL_MS - elapsed;

            if(waitTime > 0 ){
                try{
                    Thread.sleep(waitTime);
                }catch (InterruptedException e){
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("요청대기중단", e);
                }
            }

            lastRequestTime = System.currentTimeMillis();

            try {
                return client.get()
                        .uri(uri -> {
                            uri.path(path)
                                    .queryParam(paramName, paramValue)
                                    .queryParam("fmt", "json");

                            if (limit > 0) {
                                uri.queryParam("limit", limit);
                            }

                            return uri.build();
                        })
                        .retrieve()
                        .body(Map.class);
            } catch(HttpServerErrorException.ServiceUnavailable e){
                if(attempt == MaxAttempts){
                    throw e;
                }
                try{
                    Thread.sleep(2000L * attempt);
                }catch (InterruptedException ex){
                    Thread.currentThread().interrupt();

                    throw new IllegalStateException("재시도 중단", ex);
                }
            }
        }
        throw new IllegalStateException("musicbrainz 요청실패");
    }

    private Map<?,?> getCachedResponse(String cachekey,
                                       String path,
                                       String paramName,
                                       String paramValues,
                                       int limit){
        CacheEntry cached = cache.get(cachekey);

        if (cached != null){
            if(System.currentTimeMillis() < cached.expiresAt()){
                return cached.data();
            }
            cache.remove(cachekey, cached);
        }

        Map<?, ?> result = requestMusicBrainz(path, paramName, paramValues, limit);

        if(result == null){
            throw new IllegalStateException("API 응답 없음");
        }

        cache.put(cachekey, new CacheEntry(
                result,
                System.currentTimeMillis()+CACHE_TTL_MS
        ));

        return result;
    }


    public Map<?,?> searchArtists(String query){

        CacheEntry cached = cache.get(query);

        if(cached != null){
            if(System.currentTimeMillis() < cached.expiresAt()){
                return cached.data();
            }

            cache.remove(query, cached);
        }

        Map<?,?> result = requestMusicBrainz("/artist/", "query", query, 5);

        cache.put(query, new CacheEntry(
                result, System.currentTimeMillis() + CACHE_TTL_MS
        ));

        return result;

    }

    public Map<?,?> getReleases(String releaseGroupMbid){

        return getCachedResponse(
                "releases:" + releaseGroupMbid,
                "/release",
                "release-group",
                releaseGroupMbid,
                25
        );
    }

    public Map<?, ?> getReleaseAlbum(String mbid){

        String cacheKey = "release-group:"+mbid;

        CacheEntry cached = cache.get(cacheKey);

        if(cached != null){
            if(System.currentTimeMillis()< cached.expiresAt()){
                return cached.data();
            }
            cache.remove(cacheKey, cached);
        }

        Map<?,?> result = requestMusicBrainz(
                "/release-group",
                "artist",
                mbid,
                100
        );

        if(result == null){
            throw new IllegalStateException("앨범 조회 실패");
        }

        cache.put(cacheKey, new CacheEntry(
                result,
                System.currentTimeMillis() + CACHE_TTL_MS
        ));

        return result;
    }

    public List<Map<String, Object>> getReleaseAlbumSummaries(String mbid, String type){

        Map<?,?> response = getReleaseAlbum(mbid);
        List<?> groups = (List<?>) response.get("release-groups");

        List<Map<String,Object>> summaries = new ArrayList<>();

        for(Object obj : groups){
            Map<?, ?> group = (Map<?, ?>) obj;

            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("id", group.get("id"));
            summary.put("title", group.get("title"));
            summary.put("type", group.get("primary-type"));
            summary.put("date", group.get("first-release-date"));
            summary.put("coverUrl", "https://coverartarchive.org/release-group/"+ group.get("id")+"/front-500");

            summaries.add(summary);
        }

        summaries.sort(
                Comparator.comparing(
                        (Map<String, Object> item) ->
                                Objects.toString(item.get("date"), "")
                ).reversed()
        );

        if(!type.equalsIgnoreCase("all")){
            summaries.removeIf(
                    item -> !type.equalsIgnoreCase(
                            Objects.toString(item.get("type"), "")
                    )
            );
        }

        return summaries;
    }

    public Map<?, ?> getReleaseTracks(String releaseMbid){

        return getCachedResponse(
                "tracks:" + releaseMbid,
                "/release/" + releaseMbid,
                "inc",
                "recordings",
                0
        );
    }

    public List<Map<String, Object>> getReleaseTrackSummaries(String releaseMbid){

        Map<?,?> response = getReleaseTracks(releaseMbid);

        List<?> media = (List<?>) response.get("media");
        List<Map<String, Object>> summaries = new ArrayList<>();

        if(media == null){
            return summaries;
        }

        for(Object mediaObj : media){
            Map<?,?> disc = (Map<?, ?>) mediaObj;
            List<?> tracks = (List<?>) disc.get("tracks");

            if(tracks == null){
                continue;
            }

            for(Object trackObj : tracks){
                Map<?,?> track = (Map<?,?>) trackObj;
                Map<?,?> recording = (Map<?,?>) track.get("recording");

                Map<String, Object> summary = new LinkedHashMap<>();

                summary.put("disc", disc.get("position"));
                summary.put("number", track.get("number"));
                summary.put("title", track.get("title"));
                summary.put("durationMs", track.get("length"));
                summary.put("recordingId", recording != null ? recording.get("id") : null);

                summaries.add(summary);
            }
        }
        return summaries;
    }
}
