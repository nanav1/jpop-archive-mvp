package com.sisait.springbootmvp.service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
public class KaraokeSongIndex {
    private final JsonNode songs;

    public record SongCandidate(String title, String artist, int rank, String matchedTerm) {}

    public KaraokeSongIndex(JsonMapper jsonMapper) throws IOException {
        // 서버 시작 시 곡 검색용 JSON 배열을 한 번 읽어 보관한다.
        ClassPathResource resource = new ClassPathResource("search/song_search.json");
        try (InputStream input = resource.getInputStream()) {
            this.songs = jsonMapper.readTree(input);
        }

        System.out.println("곡 검색 데이터 로드: " + songs.size());
    }

    public List<SongCandidate> findSongCandidates(String query){
        String normalizedQuery = SearchMatching.normalize(query);
        if(normalizedQuery.isEmpty()){
            return List.of();
        }

        List<SongCandidate> candidates = new ArrayList<>();

        for (JsonNode song : songs){
            var match = SearchMatching.findBestMatch(
                    song.path("title_search_terms"), normalizedQuery
            );

            if(match.rank()>0){
                candidates.add(new SongCandidate(
                        song.path("title_primary").asText(),
                        song.path("artist_primary").asText(),
                        match.rank(),
                        match.term()
                ));
            }
        }

        candidates.sort((a, b) -> Integer.compare(b.rank(), a.rank()));
        return candidates;
    }
}