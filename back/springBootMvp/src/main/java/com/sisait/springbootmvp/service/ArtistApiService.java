package com.sisait.springbootmvp.service;


import jakarta.validation.constraints.Max;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.json.JsonMapper;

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

    private static final Logger log = LoggerFactory.getLogger(ArtistApiService.class);

    private final Map<String, Map<?,?>> cache = new ConcurrentHashMap<>(); //캐시

    private final KaraokeArtistIndex karaokeArtistIndex;
    private final KaraokeSongIndex karaokeSongIndex;

    private final JsonMapper jsonMapper;

    public ArtistApiService(KaraokeArtistIndex karaokeArtistIndex, KaraokeSongIndex karaokeSongIndex, JsonMapper jsonMapper){
        this.karaokeArtistIndex = karaokeArtistIndex;
        this.karaokeSongIndex = karaokeSongIndex;
        this.jsonMapper = jsonMapper;
    }

    // Lucene 쿼리 문법에 맞게 escape 적용 -- 매우 어려움
    private String LuceneValue(String value){
        return "\"" + value.replace("\\", "\\\\").replace("\"","\\\"")+"\"";
    }

    private String artistClause(String name){
        return "artist:"+ LuceneValue(name);
    }

    @Scheduled(fixedDelayString = "${api.cache.clear:1800000}") //캐시 삭제 주기
    public void clearCache() {
        cache.clear(); //캐시 삭제
        log.debug("CACHE CLEAR");
    }

    private static final long REQUEST_INTERVAL_MS = 1_100L; //요청간 간격(초)
    private long lastRequestTime = 0L;
    private static final int MAX_CLAUSES = 10;

    private synchronized Map<?, ?> requestMusicBrainz(String path,          //API 경로
                                                      String paramName,     //쿼리 이름
                                                      String paramValue,    //쿼리 값
                                                      int limit){           //받을 결과값의 갯수

        int MaxAttempts = 3;    //요청 반복시도 횟수

        for(int attempt = 1 ; attempt <= MaxAttempts; attempt++){
            //기다릴 시간 계산
            long now = System.currentTimeMillis();
            long elapsed = now - lastRequestTime;
            long waitTime = REQUEST_INTERVAL_MS - elapsed;

            if(waitTime > 0 ){
                try{
                    Thread.sleep(waitTime); // 1.1초까지 기다리게 함
                }catch (InterruptedException e){
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("요청대기중단", e);
                }
            }

            lastRequestTime = System.currentTimeMillis();   //이번 요청이 끝난 시간을 기록함

            try { // api 호출
                String rawJson = client.get()
                                .uri(uri -> {
                                    uri.path(path)
                                            .queryParam(paramName, "{parameterValue}")
                                            .queryParam("fmt", "json");

                                    if (limit > 0) {
                                        uri.queryParam("limit", limit);
                                    }

                                    var requestUri = uri.build(paramValue);
                                    log.debug("MusicBrainz URL: {}", requestUri);
                                    return requestUri;
                                })
                                .retrieve()
                                .body(String.class);

                log.debug("MusicBrainz 응답 원문 : {}",rawJson);
                return rawJson == null ? null : jsonMapper.readValue(rawJson, Map.class);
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

    private Map<?,?> getCachedResponse(String cacheKey,
                                       String path,
                                       String paramName,
                                       String paramValues,
                                       int limit){

        Map<?,?> cached = cache.get(cacheKey);

        if (cached != null){ // 캐싱된 응답이 있으면 API호출을 생략하고 반환
            log.debug("CACHE HIT: {}", cacheKey);
            return cached;
        }

        log.debug("CACHE MISS: {}", cacheKey); //캐싱된게 없으면 api호출
        Map<?, ?> result = requestMusicBrainz(path, paramName, paramValues, limit);

        if(result == null){ //응답이 없으면 오류
            throw new IllegalStateException("API 응답 없음");
        }

        cache.put(cacheKey, result);
        return result;
    }

    public Map<?,?> searchArtists(String query){
        String luceneQuery = artistQuery(query, karaokeArtistIndex.findArtistCandidates(query));
        Map<?, ?> response = searchMusicBrainz("/artist/", luceneQuery);
        Object artists = response.get("artists");
        int returnedCount = artists instanceof List<?> list ? list.size() : 0;
        log.debug("전체 건수: {}, 시작 위치: {}, 실제 반환 건수: {}",
                response.get("count"), response.get("offset"), returnedCount);
        return response;
    }

    private String artistQuery(String query, List<KaraokeArtistIndex.ArtistCandidate> candidates) {
        Set<String> clauses = new LinkedHashSet<>();

        // 사용자가 입력한 이름과 별칭을 항상 검색한다.
        clauses.add(artistClause(query));
        clauses.add("alias:" + LuceneValue(query));

        // 가라오케에서 찾은 후보의 원명을 추가한다.
        for (var candidate : candidates) {
            if (clauses.size() >= MAX_CLAUSES) {
                break;
            }
            clauses.add(artistClause(candidate.name()));
        }

        String luceneQuery = String.join(" OR ", clauses);
        log.debug("검색어: {}, 검색 후보: {}, Lucene query: {}", query, candidates, luceneQuery);

        return luceneQuery;
    }

    public Map<?, ?> searchRecordings(String query){
        var clauses = recordingClauses(query);
        String luceneQuery = clauses.isEmpty() ? "recording:" + LuceneValue(query) : String.join(" OR ", clauses);
        log.debug("곡 Lucene query: {}", luceneQuery);
        return searchMusicBrainz("/recording/", luceneQuery);
    }

    private Set<String> recordingClauses(String query) {
        var candidates = karaokeSongIndex.findSongCandidates(query);
        Set<String> clauses = new LinkedHashSet<>();

        if(!candidates.isEmpty()){
            int bestRank = candidates.get(0).rank();

            for(var candidate : candidates){
                if(candidate.rank() != bestRank || clauses.size() >= 4){
                    break;
                }

                clauses.add("(recording:"+LuceneValue(candidate.title())
                        + " AND artistname:" + LuceneValue(candidate.artist())+")");
            }
        }

        log.debug("곡 검색어: {}, 전체 후보: {}, 전송 조건: {}",
                query, candidates.size(), clauses.size());
        return clauses;
    }

    public Map<String, SearchResult> search(String query) {
        // 1. 아티스트를 먼저 조회한다. 이 응답의 이름과 별칭을 다음 검색에 활용한다.
        var candidates = karaokeArtistIndex.findArtistCandidates(query);
        String artistsQuery = artistQuery(query, candidates);
        SearchResult artists = searchSection("/artist/", artistsQuery);

        // 2. 원문과 완전히 일치한 아티스트의 이름을 검색 조건에 추가한다.
        String term = LuceneValue(query);
        Set<String> artistNameClauses = new LinkedHashSet<>();
        artistNameClauses.add("artistname:" + term);

        addExactArtistNames(query, artists, artistNameClauses);

        for (var candidate : candidates) {
            if (artistNameClauses.size() >= MAX_CLAUSES) {
                break;
            }
            // 가라오케 후보의 rank 3은 정규화한 이름 또는 별칭의 완전 일치다.
            if (candidate.rank() == 3) {
                artistNameClauses.add("artistname:" + LuceneValue(candidate.name()));
            }
        }

        // 3. 앨범은 제목, 별칭, 아티스트명 중 하나라도 일치하면 검색한다.
        String albumsQuery = "releasegroup:" + term
                + " OR alias:" + term
                + " OR " + String.join(" OR ", artistNameClauses);

        // 4. 곡은 기존 곡명 변환 조건에 원문과 같은 아티스트명 조건을 추가한다.
        Set<String> trackClauses = recordingClauses(query);
        trackClauses.add("recording:" + term);
        trackClauses.add("alias:" + term);
        trackClauses.addAll(artistNameClauses);
        String tracksQuery = String.join(" OR ", trackClauses);

        SearchResult albums = searchSection("/release-group/", albumsQuery);
        SearchResult tracks = searchSection("/recording/", tracksQuery);

        return Map.of(
                "artists", artists,
                "albums", albums,
                "tracks", tracks
        );
    }

    private void addExactArtistNames(String query, SearchResult result, Set<String> clauses) {
        // 아티스트 조회가 실패해도 search()는 나머지 조건으로 앨범·곡 검색을 계속한다.
        if (result.data() == null || !(result.data().get("artists") instanceof List<?> artists)) {
            return;
        }

        String normalizedQuery = SearchMatching.normalize(query);

        for (Object item : artists) {
            if (clauses.size() >= MAX_CLAUSES) {
                break;
            }
            if (!(item instanceof Map<?, ?> artist) || !(artist.get("name") instanceof String name)) {
                continue;
            }

            boolean nameMatches = SearchMatching.normalize(name).equals(normalizedQuery);
            if (nameMatches || hasExactAlias(artist.get("aliases"), normalizedQuery)) {
                // 별칭이 일치했을 때도 앨범·곡 쿼리에는 아티스트의 기본 이름을 넣는다.
                clauses.add("artistname:" + LuceneValue(name));
            }
        }
    }

    private boolean hasExactAlias(Object value, String normalizedQuery) {
        if (!(value instanceof List<?> aliases)) {
            return false;
        }

        for (Object item : aliases) {
            if (item instanceof Map<?, ?> alias
                    && alias.get("name") instanceof String name
                    && SearchMatching.normalize(name).equals(normalizedQuery)) {
                return true;
            }
        }

        return false;
    }

    public record SearchResult(String endpoint, String query, Map<?, ?> data, Integer upstreamStatus, String error) {}

    private SearchResult searchSection(String path, String query) {
        try {
            return new SearchResult(path, query, searchMusicBrainz(path, query), null, null);
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            log.warn("MusicBrainz 검색 실패: {} (HTTP {})", path, status);
            return new SearchResult(path, query, null, status, "검색 요청에 실패했습니다 (HTTP " + status + ").");
        } catch (RestClientException e) {
            log.warn("MusicBrainz 검색 실패: {}", path, e);
            return new SearchResult(path, query, null, null, "음악 검색 API의 응답을 받지 못했습니다.");
        }
    }

    private Map<?, ?> searchMusicBrainz(String path, String query) {
        return getCachedResponse("search:" + path + ":" + query, path, "query", query, 100);
    }


    public Map<?, ?> getReleaseAlbum(String mbid){

        String cacheKey = "release-group:"+mbid;

        return getCachedResponse(cacheKey,              //캐시키
                                "/release-group",       //api의 검색경로
                                "artist",               //api에 보낼 값의 이름
                                mbid,                   //api에 보낼 값
                                100                     //최대 결과 갯수
        );
    }

    public Map<?,?> getReleases(String releaseGroupMbid){
        //앨범 선택 시 해당 앨범의 발매판 버전들을 가지고옴
        return getCachedResponse(
                "releases:" + releaseGroupMbid,
                "/release",
                "release-group",
                releaseGroupMbid,
                25
        );
    }

    public List<Map<String, Object>> getReleaseAlbumSummaries(String mbid, String type){

        Map<?,?> response = getReleaseAlbum(mbid); //기존 매서드를 조회해서 원본 배열을 꺼냄
        List<?> groups = (List<?>) response.get("release-groups");

        List<Map<String,Object>> summaries = new ArrayList<>();

        for(Object obj : groups){ //프론트에 전달할 Map을 만듦
            Map<?, ?> group = (Map<?, ?>) obj;

            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("id", group.get("id"));
            summary.put("title", group.get("title"));
            summary.put("type", group.get("primary-type"));
            summary.put("date", group.get("first-release-date"));
            summary.put("coverUrl", "https://coverartarchive.org/release-group/"+ group.get("id")+"/front-500");

            summaries.add(summary);
        }

        summaries.sort( //발매일 문자열을 내림차순으로 정렬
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
        //앨범 선택 시 해당 앨범의 수록곡들을 가지고 옴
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

        for(Object mediaObj : media){ //하나씩 순회하며 트랙 목록이 없으면 건너뜀
            Map<?,?> disc = (Map<?, ?>) mediaObj;
            List<?> tracks = (List<?>) disc.get("tracks");

            if(tracks == null){
                continue;
            }

            for(Object trackObj : tracks){ //트랙을 하나씩 읽어 정리본을 만듦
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

    public Map<String, String> getSpotifyLink(UUID mbid) {
        Map<?, ?> artist = getCachedResponse(
                "artist-url-rels:" + mbid,
                "/artist/" + mbid,
                "inc",
                "url-rels",
                0
        );

        if (artist.get("relations") instanceof List<?> relations) {
            for (Object item : relations) {
                if (item instanceof Map<?, ?> relation
                        && relation.get("url") instanceof Map<?, ?> url
                        && url.get("resource") instanceof String link
                        && link.matches("https://open\\.spotify\\.com/artist/[A-Za-z0-9]{22}/?")) {
                    return Map.of("spotifyUrl", link);
                }
            }
        }

        // 이 아티스트의 Spotify 링크가 MusicBrainz에 등록되어 있지 않다.
        return Map.of();
    }
}
