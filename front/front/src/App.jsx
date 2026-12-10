import { useEffect, useState } from "react";
import { getJson, useApi } from "./api";
import "./App.css";

const searchTypes = {
  artists: { label: "아티스트", field: "artists" },
  albums: { label: "앨범", field: "release-groups" },
  tracks: { label: "곡", field: "recordings" },
};
const screens = { artists: "아티스트", albums: "앨범", tracks: "곡", concerts: "공연" };
const normalize = (value) => (value ?? "").normalize("NFKC").toLowerCase().replace(/\s+/g, "");
const cover = (id) => id && `https://coverartarchive.org/release-group/${id}/front-250`;
const href = (type, id, artistId) => `#/${type}/${encodeURIComponent(id)}${artistId ? "/" + encodeURIComponent(artistId) : ""}`;
const artistPath = (id) => `/api/artists/${encodeURIComponent(id)}`;

const artistPhotos = new Map();
const ARTIST_PHOTO_LIMIT = 5;
const ARTIST_PHOTO_TTL_MS = 180000;
let artistPhotoQueue = Promise.resolve();
let spotifyPausedUntil = 0;

function loadArtistPhoto(mbid) {
  const cached = artistPhotos.get(mbid);
  if (cached && cached.expiresAt > Date.now()) return cached.promise;

  // 목록과 상세가 진행 중인 조회도 공유한다. 백엔드 요청은 한 번에 하나만 보낸다.
  const entry = { expiresAt: Infinity };
  entry.promise = artistPhotoQueue.then(async () => {
    if (Date.now() < spotifyPausedUntil) {
      entry.expiresAt = spotifyPausedUntil;
      return null;
    }
    const { spotifyUrl } = await getJson(artistPath(mbid) + "/spotify-link");
    if (!spotifyUrl) return null;

    const url = `https://open.spotify.com/oembed?${new URLSearchParams({ url: spotifyUrl })}`;
    console.info("[MVP Spotify 이미지 요청]", { url });
    const response = await fetch(url, { signal: AbortSignal.timeout(8000) });
    const body = response.ok ? await response.json() : null;
    console.info("[MVP Spotify 이미지 응답]", { status: response.status, body });
    if (response.status === 429) {
      const seconds = Number(response.headers.get("Retry-After"));
      spotifyPausedUntil = Date.now() + (seconds > 0 ? seconds * 1000 : 60000);
      entry.expiresAt = spotifyPausedUntil;
    }
    return body?.thumbnail_url ? { image: body.thumbnail_url, spotifyUrl } : null;
  }).catch((error) => {
    console.warn("[MVP Spotify 이미지 조회 실패]", error.message);
    return null;
  }).finally(() => {
    if (entry.expiresAt === Infinity) entry.expiresAt = Date.now() + ARTIST_PHOTO_TTL_MS;
    for (const [id, photo] of artistPhotos) {
      if (photo.expiresAt <= Date.now()) artistPhotos.delete(id);
    }
  });
  artistPhotos.set(mbid, entry);
  artistPhotoQueue = entry.promise;
  return entry.promise;
}

function useArtistPhoto(mbid) {
  const [result, setResult] = useState(null);
  useEffect(() => {
    if (!mbid) return;
    let active = true;
    loadArtistPhoto(mbid).then((photo) => {
      if (active) setResult({ mbid, photo });
    });
    return () => { active = false; };
  }, [mbid]);
  return result?.mbid === mbid ? result?.photo : null;
}

function duration(ms) {
  if (ms == null) return "–";
  const seconds = Math.round(ms / 1000);
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`;
}

function eventDate(value = "") {
  return value.split("-").reverse().join("-");
}

function venue(show) {
  return [show.venue?.name, show.venue?.city?.name, show.venue?.city?.country?.name].filter(Boolean).join(" · ");
}

function eventTitle(show) {
  return show.tour?.name || `${show.artist?.name || "아티스트"} 공연`;
}

function artistImage(artist) {
  // MusicBrainz에 연결된 Wikimedia Commons 이미지가 있을 때만 사용한다.
  for (const relation of artist.relations ?? []) {
    if (relation.type !== "image") continue;
    const url = relation.url?.resource ?? "";
    const match = url.match(/^https:\/\/commons\.wikimedia\.org\/wiki\/File:(.+)$/i);
    if (match) return `https://commons.wikimedia.org/wiki/Special:FilePath/${match[1]}?width=300`;
  }
  return undefined;
}

function creditsText(item) {
  return item["artist-credit"]?.map((credit) => (credit.name || credit.artist?.name || "") + (credit.joinphrase || "")).join("");
}

function ArtistLinks({ item, onOpen }) {
  return item["artist-credit"]?.map((credit, index) => (
    <span key={index}>
      {credit.artist?.id
        ? <a href={href("artists", credit.artist.id)}
            onClick={() => onOpen("artists", { name: credit.name, ...credit.artist })}>{credit.name || credit.artist.name}</a>
        : credit.name}
      {credit.joinphrase}
    </span>
  ));
}

function Artwork({ src, type }) {
  const [failed, setFailed] = useState("");
  return <span className={`artwork artwork-${type}`} aria-hidden="true">
    {src && src !== failed
      ? <img src={src} alt="" loading="lazy" onError={() => setFailed(src)} />
      : <span>{{ artists: "◎", albums: "◉", tracks: "♪", concerts: "◇" }[type]}</span>}
  </span>;
}

function RowArtwork({ item }) {
  const photo = useArtistPhoto(item.photoMbid);
  return <Artwork src={photo?.image || item.image} type={item.type} />;
}

function Rows({ items, onOpen }) {
  return <ul className="rows">{items.map((item) => (
    <li key={item.id}>
      <a className="row" href={href(item.type, item.id, item.artistId)}
        onClick={() => onOpen(item.type, item.data, item.artistId)}>
        <RowArtwork item={item} />
        <span className="row-text"><strong>{item.title}</strong>{item.meta && <small>{item.meta}</small>}</span>
        <span className="arrow" aria-hidden="true">↗</span>
      </a>
    </li>
  ))}</ul>;
}

function Status({ request, children }) {
  if (request.loading) return <p className="notice" role="status">불러오는 중…</p>;
  if (request.error) return <div className="notice error" role="alert">
    <span>{request.error}</span><button type="button" onClick={request.retry}>다시 시도</button>
  </div>;
  return request.data == null ? null : children(request.data);
}

function Section({ title, action, children }) {
  return <section className="section"><div className="section-heading"><h2>{title}</h2>{action}</div>{children}</section>;
}

function Details({ type, title, image, children, source }) {
  return <section className="detail">
    <Artwork type={type} src={image} />
    <div><p className="eyebrow">{screens[type]} 상세</p><h1>{title}</h1>{children}
      {source && <a className="source" href={source.url} target="_blank" rel="noreferrer">{source.label} 원문 ↗</a>}
    </div>
  </section>;
}

function Facts({ fields }) {
  return <dl className="facts">{fields.filter(([, value]) => value != null && value !== "").map(([label, value]) => (
    <div key={label}><dt>{label}</dt><dd>{value}</dd></div>
  ))}</dl>;
}

function albumRow(album) {
  const date = album.date || album["first-release-date"];
  return {
    id: album.id, title: album.title, type: "albums", image: cover(album.id), data: album,
    meta: [creditsText(album), date?.slice(0, 4), album.type || album["primary-type"]].filter(Boolean).join(" · "),
  };
}

function SearchSection({ type, query, active, onSelect, onOpen, request }) {
  const config = searchTypes[type];
  if (active !== "all" && active !== type) return null;
  const results = request.data?.[config.field] ?? [];
  if (active === "all" && request.data && !results.length) return null;

  // 원래 검색어와 정확히 일치하는 이름·별칭을 앞에 놓고, 그 외에는 API 순서를 유지한다.
  const exact = (item) => [item.name, item.title, ...(item.aliases ?? []).map((alias) => alias.name)]
    .some((value) => normalize(value) === normalize(query));
  const sorted = [...results].sort((a, b) => Number(exact(b)) - Number(exact(a)));
  const visible = active === "all" ? sorted.slice(0, ARTIST_PHOTO_LIMIT) : sorted;
  return <Section title={config.label} action={active === "all" && results.length > 5
    ? <button className="text-button" onClick={() => onSelect(type)}>더보기 <span aria-hidden="true">→</span></button>
    : null}>
    <Status request={request}>{() => visible.length ? <Rows onOpen={onOpen} items={visible.map((item, index) => {
      if (type === "albums") return albumRow(item);
      return {
        id: item.id, type, title: item.name || item.title,
        data: item,
        photoMbid: type === "artists" && index < ARTIST_PHOTO_LIMIT ? item.id : undefined,
        image: type === "artists" ? artistImage(item) : undefined,
        meta: type === "artists" ? [item.country, item.disambiguation].filter(Boolean).join(" · ")
          : [creditsText(item), item.disambiguation, item.length != null && duration(item.length)].filter(Boolean).join(" · "),
      };
    })} /> : <p className="notice">검색 결과가 없습니다.</p>}</Status>
  </Section>;
}

function SearchPage({ query, onOpen }) {
  const [active, setActive] = useState("all");
  return <>
    {query && <div className="page-heading"><p>“{query}” 검색 결과</p></div>}
    {query && <SearchResults query={query} active={active} setActive={setActive} onOpen={onOpen} />}
  </>;
}

function SearchResults({ query, active, setActive, onOpen }) {
  // 탭을 바꿔도 같은 통합 응답을 사용하므로 검색을 다시 요청하지 않는다.
  const request = useApi(`/api/search?${new URLSearchParams({ query })}`);
  const empty = Object.entries(searchTypes).every(([type, config]) =>
    request.data?.[type]?.data && !request.data[type].data[config.field]?.length);
  return <>
    <div className="tabs" role="group" aria-label="검색 유형">
      {Object.entries({ all: "전체", ...screens }).filter(([value]) => value !== "concerts").map(([value, label]) => (
        <button key={value} aria-pressed={active === value} onClick={() => setActive(value)}>{label}</button>
      ))}
    </div>
    <Status request={request}>{(sections) => active === "all" && empty
      ? <p className="notice">검색 결과가 없습니다.</p>
      : Object.keys(searchTypes).map((type) => <SearchSection key={type} type={type}
        query={query} active={active} onSelect={setActive} onOpen={onOpen}
        request={{ ...sections[type], retry: request.retry }} />)}</Status>
  </>;
}

function ArtistPage({ id, data, onOpen }) {
  const photo = useArtistPhoto(id);
  const albums = useApi(artistPath(id) + "/release-groups/summary");
  const [albumType, setAlbumType] = useState("all");
  const [allAlbums, setAllAlbums] = useState(false);
  return <>
      <Details type="artists" title={data.name} image={photo?.image || artistImage(data)}
        source={photo ? { label: "Spotify", url: photo.spotifyUrl } : null}>
        {data.disambiguation && <p>{data.disambiguation}</p>}
        <Facts fields={[
          ["별칭", [...new Set((data.aliases ?? []).map((alias) => alias.name).filter((name) => name && name !== data.name))].join(" · ")],
          ["국가", data.area?.name || data.country], ["활동 시작", data["life-span"]?.begin?.slice(0, 4)], ["유형", data.type],
        ]} />
      </Details>
    <ArtistConcerts id={id} image={artistImage(data)} onOpen={onOpen} />
    <Section title={allAlbums ? "전체 앨범" : "최근 발매 앨범"} action={albums.data?.length > 3
      ? <button className="text-button" onClick={() => setAllAlbums(!allAlbums)}>{allAlbums ? "접기" : "전체 앨범 보기"}</button>
      : null}>
      <Status request={albums}>{(items) => {
        const visible = allAlbums ? items.filter((album) => albumType === "all" || album.type === albumType) : items.slice(0, 3);
        return <>
          {allAlbums && <label className="select-field">발매 유형 <select value={albumType} onChange={(e) => setAlbumType(e.target.value)}>
            <option value="all">전체</option>
            {[...new Set(items.map((album) => album.type).filter(Boolean))].map((type) => <option key={type}>{type}</option>)}
          </select></label>}
          {visible.length ? <Rows onOpen={onOpen} items={visible.map((album) => albumRow({
            ...album, "artist-credit": [{ artist: { id, name: data.name } }],
          }))} /> : <p className="notice">등록된 앨범이 없습니다.</p>}
        </>;
      }}</Status>
    </Section>
  </>;
}

function ArtistConcerts({ id, image, onOpen }) {
  const [expanded, setExpanded] = useState(false);
  const shows = useApi(artistPath(id) + "/setlists");
  const toRow = (show) => ({
    id: show.id, artistId: id, type: "concerts", title: eventTitle(show), image, data: { ...show, image },
    meta: [eventDate(show.eventDate), venue(show)].filter(Boolean).join(" · "),
  });
  const [today] = useState(() => new Date().toLocaleDateString("sv-SE", { timeZone: "Asia/Seoul" }));
  return <Section title="공연" action={shows.data?.setlist?.length || expanded
    ? <button className="text-button" onClick={() => setExpanded(!expanded)}>{expanded ? "접기" : "공연 더보기"}</button> : null}>
    <Status request={shows}>{(data) => {
      const valid = (data.setlist ?? []).filter((show) => show.id);
      if (expanded) return <>
        {valid.length ? <Rows onOpen={onOpen} items={valid.map(toRow)} /> : <p className="notice">등록된 공연이 없습니다.</p>}
        {data.total > valid.length && <p className="notice">등록된 {data.total}건 중 최근 {valid.length}건을 표시합니다.</p>}
      </>;
      const upcoming = valid.filter((show) => eventDate(show.eventDate) >= today)
        .sort((a, b) => eventDate(a.eventDate).localeCompare(eventDate(b.eventDate)));
      const past = valid.filter((show) => eventDate(show.eventDate) && eventDate(show.eventDate) < today)
        .sort((a, b) => eventDate(b.eventDate).localeCompare(eventDate(a.eventDate)));
      return <div className="split">
        <div><h3>다가오는 공연</h3>{upcoming.length ? <Rows onOpen={onOpen} items={upcoming.slice(0, 3).map(toRow)} />
          : <p className="notice">등록된 예정 공연이 없습니다.</p>}</div>
        <div><h3>지난 공연</h3>{past.length ? <Rows onOpen={onOpen} items={past.slice(0, 3).map(toRow)} />
          : <p className="notice">등록된 지난 공연이 없습니다.</p>}</div>
      </div>;
    }}</Status>
  </Section>;
}

function AlbumPage({ id, data, onOpen }) {
  const releases = useApi(`/api/release-groups/${id}/releases`);
  const [selected, setSelected] = useState("");
  const list = releases.data?.releases ?? [];
  // 기존 MVP와 같이 일본 공식 발매 버전을 우선 선택한다.
  const release = selected || (list.find((item) => item.status === "Official" && item.country === "JP" && item.packaging === "Book")
    ?? list.find((item) => item.status === "Official" && item.country === "JP")
    ?? list.find((item) => item.status === "Official") ?? list[0])?.id;
  const tracks = useApi(release ? `/api/releases/${release}/tracks/summary` : null);

  return <>
    <Details type="albums" title={data.title} image={cover(id)}>
      <p className="byline"><ArtistLinks item={data} onOpen={onOpen} /></p>
      <Facts fields={[["최초 발매", data["first-release-date"] || data.date], ["유형", data["primary-type"] || data.type],
        ["선택한 발매판 수록곡", tracks.data?.length == null ? null : `${tracks.data.length}곡`]]} />
    </Details>
    <Section title="수록곡">
      <Status request={releases}>{() => list.length ? <>
        <label className="select-field">발매 버전 <select value={release || ""} onChange={(e) => setSelected(e.target.value)}>
          {list.map((item) => <option key={item.id} value={item.id}>
            {[item.title, item.date, item.country, item.packaging, item.disambiguation].filter(Boolean).join(" · ")}
          </option>)}
        </select></label>
        <Status request={tracks}>{(data) => data.length ? <ol className="track-list">
          {data.map((track, index) => <li key={index}>
            <span className="track-number">{track.disc > 1 ? `${track.disc}–` : ""}{track.number}</span>
            {track.recordingId ? <a href={href("tracks", track.recordingId)} onClick={() => onOpen("tracks", {
              id: track.recordingId, title: track.title, length: track.durationMs,
            })}>{track.title}</a> : <span>{track.title}</span>}
            <time>{duration(track.durationMs)}</time>
          </li>)}
        </ol> : <p className="notice">등록된 수록곡이 없습니다.</p>}</Status>
      </> : <p className="notice">등록된 발매 버전이 없습니다.</p>}</Status>
    </Section>
  </>;
}

function TrackPage({ data, onOpen }) {
  return <Details type="tracks" title={data.title}>
    <p className="byline"><ArtistLinks item={data} onOpen={onOpen} /></p>
    <Facts fields={[["최초 발매", data["first-release-date"]], ["재생 시간", duration(data.length)], ["설명", data.disambiguation]]} />
  </Details>;
}

function SetlistSongs({ show, onOpen }) {
  const [expanded, setExpanded] = useState(false);
  const [selection, setSelection] = useState(null);
  const entries = (show.sets?.set ?? []).flatMap((set) => (set.song ?? []).map((song) => ({
    ...song, setLabel: set.name || (set.encore ? `앵콜 ${set.encore}` : ""),
  })));
  const mbid = selection?.cover?.mbid || show.artist?.mbid;
  const request = useApi(selection && mbid
    ? `/api/recordings?${new URLSearchParams({ query: selection.name })}` : null);
  const matches = (request.data?.recordings ?? []).filter((song) =>
    normalize(song.title) === normalize(selection?.name) &&
    song["artist-credit"]?.some((credit) => credit.artist?.id === mbid));
  return <Section title="세트리스트" action={entries.length > 8
    ? <button className="text-button" onClick={() => setExpanded(!expanded)}>{expanded ? "접기" : "더보기"}</button> : null}>
    {entries.length ? <ol className="track-list">
      {(expanded ? entries : entries.slice(0, 8)).map((song, index) => <li key={index}>
        <span className="track-number">{index + 1}</span>
        {!song.tape && song.name && (song.cover?.mbid || show.artist?.mbid)
          ? <button className="text-button song-button" onClick={() => setSelection(song)}>{song.name}</button>
          : <span>{song.name}</span>}
        <small>{[song.setLabel, song.tape && "테이프 재생"].filter(Boolean).join(" · ")}</small>
      </li>)}
    </ol> : <p className="notice">등록된 세트리스트가 없습니다.</p>}
    {selection && <div className="song-matches">
      <h3>{selection.name} · 곡 상세 연결</h3>
      <Status request={request}>{() => matches.length
        ? <Rows onOpen={onOpen} items={matches.map((song) => ({
          id: song.id, type: "tracks", title: song.title, data: song,
          meta: [song.disambiguation, duration(song.length)].filter(Boolean).join(" · "),
        }))} />
        : <p className="notice">곡명과 아티스트가 일치하는 녹음을 찾지 못했습니다.</p>}</Status>
    </div>}
  </Section>;
}

function ConcertPage({ data: show, onOpen }) {
  const [today] = useState(() => new Date().toLocaleDateString("sv-SE", { timeZone: "Asia/Seoul" }));
  const date = eventDate(show.eventDate);
  return <>
      <Details type="concerts" title={eventTitle(show)} image={show.image}
        source={show.url ? { label: "setlist.fm", url: show.url } : null}>
        {show.artist?.mbid && <p className="byline"><a href={href("artists", show.artist.mbid)}
          onClick={() => onOpen("artists", { id: show.artist.mbid, name: show.artist.name })}>{show.artist.name}</a></p>}
        <Facts fields={[["공연일", date], ["장소", venue(show)], ["상태", date && (date < today ? "종료" : date > today ? "개최 예정" : "오늘")]]} />
      </Details>
      <Section title="예매 정보"><p className="notice">등록된 티켓 가격 및 예매 정보가 없습니다.</p></Section>
      <SetlistSongs show={show} onOpen={onOpen} />
  </>;
}

function App() {
  const [hash, setHash] = useState(window.location.hash);
  const [details, setDetails] = useState({});
  const [route, queryString = ""] = hash.split("?");
  const [, screen, id, artistId] = route.slice(1).split("/");
  const detail = id && details[href(screen, id, artistId)];
  const query = new URLSearchParams(queryString).get("q") ?? "";
  const [input, setInput] = useState(query);
  useEffect(() => {
    const navigate = () => {
      const next = window.location.hash;
      setHash(next);
      if (next.startsWith("#/search")) {
        setInput(new URLSearchParams(next.split("?")[1]).get("q") ?? "");
      }
      window.scrollTo(0, 0);
    };
    window.addEventListener("hashchange", navigate);
    return () => window.removeEventListener("hashchange", navigate);
  }, []);

  function search(event) {
    event.preventDefault();
    const trimmed = input.trim();
    if (!trimmed) return;
    console.info("[MVP 검색 입력]", { original: input, query: trimmed });
    const next = `#/search?${new URLSearchParams({ q: trimmed })}`;
    if (window.location.hash === next) setSearchVersion((value) => value + 1);
    else window.location.assign(next);
  }

  function goBack() {
    window.history.back();
  }

  function rememberDetail(type, data, parentArtistId) {
    const key = href(type, data.id, parentArtistId);
    // 이전 화면으로 돌아갈 때 해당 항목을 다시 조회하지 않도록 선택한 데이터를 보관한다.
    setDetails((previous) => ({ ...previous, [key]: { ...previous[key], ...data } }));
  }

  const [searchVersion, setSearchVersion] = useState(0);
  const pages = { artists: ArtistPage, albums: AlbumPage, tracks: TrackPage, concerts: ConcertPage };
  const Page = Object.hasOwn(pages, screen) ? pages[screen] : null;
  return <main>
      <form className="search-form" onSubmit={search} role="search">
        <input type="search" aria-label="아티스트, 앨범, 곡 검색" placeholder="아티스트, 앨범, 곡 검색"
          value={input} onChange={(event) => setInput(event.target.value)} required />
        <button className="search-button" type="submit">검색</button>
      </form>
      {Page && detail ? <>
          <nav className="detail-nav" aria-label="상세 화면 이동">
            <a href="#/search">첫 화면</a>
            <button type="button" onClick={goBack}>이전 화면</button>
          </nav>
          <Page key={route} id={id} data={detail} onOpen={rememberDetail} />
        </>
        : !screen || screen === "search" ? <SearchPage key={`${query}:${searchVersion}`} query={query} onOpen={rememberDetail} />
        : <p className="notice">페이지를 찾을 수 없습니다.</p>}
  </main>;
}

export default App;
