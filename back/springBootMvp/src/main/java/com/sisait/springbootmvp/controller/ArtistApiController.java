package com.sisait.springbootmvp.controller;

import com.sisait.springbootmvp.service.ArtistApiService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import java.nio.file.Path;
import java.util.Map;

@RestController
@CrossOrigin(origins = "*")
public class ArtistApiController {

    private final ArtistApiService artistApiService;

    public ArtistApiController(ArtistApiService artistApiService){
        this.artistApiService = artistApiService;
    }

    @GetMapping("/api/artists")
    public ResponseEntity<?> searchArtists(@RequestParam String query){

        try{
            return ResponseEntity.ok(
                    artistApiService.searchArtists(query)
            );
        }catch (HttpServerErrorException.ServiceUnavailable e){

            return ResponseEntity.status(503)
                    .body(Map.of(
                            "error",
                            "서버 응답 없음"
                    ));
        }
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
}
