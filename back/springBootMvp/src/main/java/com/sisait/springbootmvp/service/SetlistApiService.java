package com.sisait.springbootmvp.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class SetlistApiService {
    private final RestClient client = RestClient.builder()
            .baseUrl("https://api.setlist.fm/rest/1.0")
            .build();

    private final String apiKey;

    private static final long REQUEST_INTERVAL_MS = 600;
    private long lastRequestStartedAt = 0;

    private void waitNextRequest() {
        long elapsed = System.currentTimeMillis() - lastRequestStartedAt;
        long waitMs = REQUEST_INTERVAL_MS - elapsed;

        if (waitMs > 0) {
            try {
                Thread.sleep(waitMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("세트리스트 요청 대기 중단", e);
            }
        }

        lastRequestStartedAt = System.currentTimeMillis();
    }

    public SetlistApiService(@Value("${SETLIST_FM_API_KEY:}") String apiKey) {
        this.apiKey = apiKey;
    }

    public synchronized String getArtistSetlists(String artistMbid) {
        if (apiKey.isBlank()) {
            throw new IllegalStateException("SETLIST_FM_API_KEY 설정이 비어 있습니다.");
        }

        waitNextRequest();
        // Artist MBID는 요청 경로에 넣고, API 키는 헤더로 전달한다.
        return client.get()
                .uri("/artist/{mbid}/setlists?p=1", artistMbid)
                .header("x-api-key", apiKey)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(String.class);
    }
}
