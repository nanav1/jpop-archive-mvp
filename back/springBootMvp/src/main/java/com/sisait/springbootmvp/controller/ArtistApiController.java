package com.sisait.springbootmvp.controller;

import com.sisait.springbootmvp.service.ArtistApiService;
import com.sisait.springbootmvp.service.SetlistApiService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

@RestController
@CrossOrigin(origins = "*")
public class ArtistApiController {
    //생성자 주입
    private final ArtistApiService artistApiService;

    private final SetlistApiService setlistApiService;

    public ArtistApiController(
            ArtistApiService artistApiService,
            SetlistApiService setlistApiService
    ) {
        this.artistApiService = artistApiService;
        this.setlistApiService = setlistApiService;
    }

    @GetMapping("/api/artists")
    // 프론트의 검색 요청을 받아                                ↓검색어를 Service에 전달
    public ResponseEntity<?> searchArtists(@RequestParam String query){

        if(query.isBlank()){
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "검색어 입력하세여"));
        }

            return ResponseEntity.ok(
                    artistApiService.searchArtists(query));
    }

    @GetMapping("/api/recordings")
    public ResponseEntity<?> searchRecordings(@RequestParam String query) {
        if (query.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "검색어를 입력해 주세요."));
        }
        return ResponseEntity.ok(artistApiService.searchRecordings(query));
    }

    @GetMapping("/api/search")
    public ResponseEntity<?> search(@RequestParam String query) {
        if (query.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "검색어를 입력해 주세요."));
        }
        return ResponseEntity.ok(artistApiService.search(query.strip()));
    }


    @GetMapping("/api/artists/{mbid}/release-groups")
    public ResponseEntity<?> getReleaseGroups(@PathVariable String mbid){
        return ResponseEntity.ok(
                artistApiService.getReleaseAlbum(mbid)
        );
    }

    @GetMapping("/api/artists/{mbid}/release-groups/summary")
    public ResponseEntity<?> getReleaseGroupSummaries(
            @PathVariable String mbid,
            @RequestParam(defaultValue = "all") String type) {

        return ResponseEntity.ok(
                artistApiService.getReleaseAlbumSummaries(mbid, type)
        );
    }

    @GetMapping("/api/release-groups/{mbid}/releases")
    public ResponseEntity<?> getReleases(@PathVariable String mbid){
        return ResponseEntity.ok(artistApiService.getReleases(mbid));
    }

    @GetMapping("/api/releases/{mbid}/tracks")
    public ResponseEntity<?> getReleaseTracks(@PathVariable String mbid){
        return ResponseEntity.ok(artistApiService.getReleaseTracks(mbid));
    }

    @GetMapping("/api/releases/{mbid}/tracks/summary")
    public ResponseEntity<?> getReleaseTracksSummaries(@PathVariable String mbid){
        return ResponseEntity.ok(artistApiService.getReleaseTrackSummaries(mbid));
    }

    @ExceptionHandler(HttpServerErrorException.ServiceUnavailable.class)
    public ResponseEntity<Map<String, String>> handleMusicBrainzUnavailable() {
        return ResponseEntity.status(503)
                .body(Map.of("error", "서버 응답 없음"));
    }
    @GetMapping("/api/artists/{mbid}/setlists")
    public ResponseEntity<String> getArtistSetlists(@PathVariable String mbid) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(setlistApiService.getArtistSetlists(mbid));
    }

    @GetMapping("/api/artists/{mbid}/spotify-link")
    public Map<String, String> getSpotifyLink(@PathVariable UUID mbid) {
        return artistApiService.getSpotifyLink(mbid);
    }
}
