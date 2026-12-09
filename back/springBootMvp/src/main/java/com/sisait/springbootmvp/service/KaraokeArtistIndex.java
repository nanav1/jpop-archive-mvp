package com.sisait.springbootmvp.service;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Component
public class KaraokeArtistIndex {

    private final JsonNode artists;

    public record ArtistCandidate(String name, int rank, String matchedTerm){}



    public KaraokeArtistIndex(JsonMapper jsonMapper) throws IOException {

        ClassPathResource resource =
                new ClassPathResource("search/artist_search.json"); //리소스에 있는 파일을 찾음

        try (InputStream input = resource.getInputStream()) {
            this.artists = jsonMapper.readTree(input);
        }

        System.out.println("Artist 검색어 데이터 로드: "+artists.size());
    }

    public List<ArtistCandidate> findArtistCandidates(String query){
        String normalizedQuery = SearchMatching.normalize(query);

        if(normalizedQuery.isEmpty()){
            return List.of();
        }

        List<ArtistCandidate> candidates = new ArrayList<>();

        for(JsonNode artist : artists) {
            var searchMatch = SearchMatching.findBestMatch(artist.path("search_terms"), normalizedQuery);
            var koreanMatch = SearchMatching.findBestMatch(artist.path("artist_ko_names"), normalizedQuery);

            var best = koreanMatch.rank() >= searchMatch.rank() ? koreanMatch : searchMatch;

            if (best.rank() > 0) {
                candidates.add(new ArtistCandidate(
                        artist.path("artist_primary").asText(),
                        best.rank(),
                        best.term()
                ));
            }
        }

        candidates.sort((a, b) -> Integer.compare(b.rank(), a.rank()));
        return candidates;
    }
}