
import { useState } from "react";

const API = import.meta.env.VITE_API_URL || "http://localhost:8085";

async function getJson(path) {
  const response = await fetch(API + path);

  if (!response.ok) {
    throw new Error(`API 요청 실패 (${response.status})`);
  }

  return response.json();
}

function App() {
  const [query, setQuery] = useState("");
  const [artists, setArtists] = useState([]);
  const [artist, setArtist] = useState(null);

  const [albumType, setAlbumType] = useState("EP");
  const [albums, setAlbums] = useState([]);
  const [album, setAlbum] = useState(null);

  const [releases, setReleases] = useState([]);
  const [releaseId, setReleaseId] = useState("");
  const [tracks, setTracks] = useState([]);

  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");

  // 아티스트 검색
  async function searchArtists(e) {
    e.preventDefault();
    if (!query.trim()) return;

    setLoading(true);
    setError("");
    setArtist(null);

    try {
      const data = await getJson(
        `/api/artists?query=${encodeURIComponent(query)}`
      );
      setArtists(data.artists ?? []);
    } catch (e) {
      setError(e.message);
    } finally {
      setLoading(false);
    }
  }

  // 음반 목록 조회
  async function loadAlbums(mbid, type) {
    setLoading(true);
    setError("");
    setAlbums([]);
    setAlbum(null);
    setReleases([]);
    setTracks([]);

    try {
      const data = await getJson(
        `/api/artists/${mbid}/release-groups/summary?type=${type}`
      );
      setAlbums(data);
    } catch (e) {
      setError(e.message);
    } finally {
      setLoading(false);
    }
  }

  // 아티스트 선택
  function selectArtist(selected) {
    setArtist(selected);
    setAlbumType("EP");
    loadAlbums(selected.id, "EP");
  }

  // 음반 선택 → 발매 버전 조회 → 수록곡 조회
  async function selectAlbum(selected) {
    setAlbum(selected);
    setReleases([]);
    setTracks([]);
    setReleaseId("");
    setLoading(true);
    setError("");

    try {
      const data = await getJson(
        `/api/release-groups/${selected.id}/releases`
      );

      const list = data.releases ?? [];
      setReleases(list);

      // 일본 공식 발매 버전을 우선 선택
      const chosen =
        list.find(r =>
          r.status === "Official" &&
          r.country === "JP" &&
          r.packaging === "Book"
        ) ??
        list.find(r =>
          r.status === "Official" && r.country === "JP"
        ) ??
        list.find(r => r.status === "Official") ??
        list[0];

      if (!chosen) {
        setError("등록된 발매 버전이 없습니다.");
        return;
      }

      setReleaseId(chosen.id);

      const trackData = await getJson(
        `/api/releases/${chosen.id}/tracks/summary`
      );

      setTracks(trackData);
    } catch (e) {
      setError(e.message);
    } finally {
      setLoading(false);
    }
  }

  // 발매 버전 변경 시 수록곡 다시 조회
  async function changeRelease(id) {
    setReleaseId(id);
    setTracks([]);
    setLoading(true);
    setError("");

    try {
      const data = await getJson(
        `/api/releases/${id}/tracks/summary`
      );
      setTracks(data);
    } catch (e) {
      setError(e.message);
    } finally {
      setLoading(false);
    }
  }

  // 밀리초 → 분:초
  function formatTime(ms) {
    if (ms == null) return "-";

    const seconds = Math.round(ms / 1000);
    const min = Math.floor(seconds / 60);
    const sec = String(seconds % 60).padStart(2, "0");

    return `${min}:${sec}`;
  }

  return (
    <main style={{
      maxWidth: 850,
      margin: "40px auto",
      padding: 20
    }}>
      <h1>J-POP Archive</h1>

      {!artist ? (
        <>
          <form onSubmit={searchArtists}>
            <input
              value={query}
              onChange={e => setQuery(e.target.value)}
              placeholder="아티스트 검색"
            />
            <button type="submit">검색</button>
          </form>

          {artists.map(a => (
            <div
              key={a.id}
              onClick={() => selectArtist(a)}
              style={itemStyle}
            >
              <strong>{a.name}</strong>
              <span style={{ marginLeft: 15 }}>
                {a.country ?? ""}
              </span>
            </div>
          ))}
        </>
      ) : (
        <>
          <button onClick={() => {
            setArtist(null);
            setAlbum(null);
          }}>
            ← 검색 결과로
          </button>

          <h2>{artist.name}</h2>
          <p>
            {artist.country ?? "국가 미상"}
            {" · "}
            {artist.type ?? "유형 미상"}
          </p>
          <p>{artist.disambiguation}</p>

          <hr />

          <h2>음반 목록</h2>

          <select
            value={albumType}
            onChange={e => {
              setAlbumType(e.target.value);
              loadAlbums(artist.id, e.target.value);
            }}
          >
            <option value="EP">EP</option>
            <option value="Album">Album</option>
            <option value="Single">Single</option>
            <option value="all">전체</option>
          </select>

          <div style={albumGridStyle}>
            {albums.map(a => (
              <div
                key={a.id}
                onClick={() => selectAlbum(a)}
                style={{
                  ...itemStyle,
                  background: album?.id === a.id
                    ? "#e5efff"
                    : "white"
                }}
              >
                <img
                  src={a.coverUrl}
                  alt={a.title}
                  loading="lazy"
                  onError={e => {
                    e.currentTarget.style.visibility = "hidden";
                  }}
                  style={{
                    width: "100%",
                    aspectRatio: "1",
                    objectFit: "cover"
                  }}
                />

                <strong>{a.title}</strong>
                <p>{a.date || "날짜 미상"}</p>
                <small>{a.type ?? "기타"}</small>
              </div>
            ))}
          </div>

          {album && (
            <section style={{ marginTop: 35 }}>
              <hr />
              <h2>{album.title} — 수록곡</h2>

              <p>발매 버전 선택</p>
              <select
                value={releaseId}
                onChange={e => changeRelease(e.target.value)}
              >
                {releases.map(r => (
                  <option key={r.id} value={r.id}>
                    {r.date || "날짜 미상"}
                    {" / "}
                    {r.country || "국가 미상"}
                    {" / "}
                    {r.packaging || "매체 미상"}
                  </option>
                ))}
              </select>

              <ol>
                {tracks.map((track, index) => (
                  <li
                    key={`${track.disc}-${track.number}-${index}`}
                    style={{ padding: 8 }}
                  >
                    {track.title}
                    <span style={{
                      float: "right",
                      color: "#777"
                    }}>
                      {formatTime(track.durationMs)}
                    </span>
                  </li>
                ))}
              </ol>
            </section>
          )}
        </>
      )}

      {loading && <p>불러오는 중...</p>}
      {error && <p style={{ color: "red" }}>{error}</p>}
    </main>
  );
}

const itemStyle = {
  padding: 12,
  marginTop: 10,
  border: "1px solid #ddd",
  borderRadius: 8,
  cursor: "pointer"
};

const albumGridStyle = {
  display: "grid",
  gridTemplateColumns: "repeat(auto-fill, minmax(150px, 1fr))",
  gap: 15,
  marginTop: 20
};

export default App;
