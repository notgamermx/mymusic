const REPO = "notgamermx/mymusic";
const RELEASES_PAGE = `https://github.com/${REPO}/releases`;
const LATEST_RELEASE_API = `https://api.github.com/repos/${REPO}/releases/latest`;
const ALL_RELEASES_API = `https://api.github.com/repos/${REPO}/releases?per_page=5`;

function formatSize(bytes) {
  if (!Number.isFinite(bytes) || bytes <= 0) return "";
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
}

async function fetchLatestRelease() {
  const headers = { Accept: "application/vnd.github+json" };

  const latestRes = await fetch(LATEST_RELEASE_API, { headers });
  if (latestRes.ok) return latestRes.json();

  const listRes = await fetch(ALL_RELEASES_API, { headers });
  if (!listRes.ok) return null;
  const releases = await listRes.json();
  if (!Array.isArray(releases)) return null;
  return releases.find((rel) => !rel.draft) || null;
}

async function loadRelease() {
  const pillText = document.querySelector("#version-pill-text");
  const primaryBtn = document.querySelector("#primary-download");
  const primaryLabel = document.querySelector("#primary-download-label");
  const releaseMeta = document.querySelector("#release-meta");
  const windowsLink = document.querySelector("#windows-download");

  try {
    const release = await fetchLatestRelease();
    if (!release) throw new Error("No release yet");

    const assets = Array.isArray(release.assets) ? release.assets : [];
    const apk = assets.find((a) => a.name.toLowerCase().endsWith(".apk"));
    const win =
      assets.find((a) => a.name.toLowerCase().endsWith(".exe")) ||
      assets.find((a) => a.name.toLowerCase().endsWith(".msi"));

    const tag = release.tag_name || "";
    if (pillText && tag) {
      pillText.textContent = `NEW VERSION · ${tag.toUpperCase()}`;
    }

    if (apk && primaryBtn) {
      primaryBtn.href = apk.browser_download_url;
      if (primaryLabel) primaryLabel.textContent = "DOWNLOAD NOW";
      if (releaseMeta) {
        releaseMeta.textContent = ["Android APK", tag, formatSize(apk.size)].filter(Boolean).join(" · ");
      }
    } else if (releaseMeta) {
      releaseMeta.textContent = `Latest release ${tag} available on GitHub`;
    }

    if (win && windowsLink) {
      const ext = win.name.toLowerCase().endsWith(".exe") ? "EXE" : "MSI";
      windowsLink.href = win.browser_download_url;
      windowsLink.textContent = `Windows ${ext} (${formatSize(win.size)}) ↓`;
      windowsLink.classList.remove("is-hidden");
    }
  } catch {
    if (primaryBtn) primaryBtn.href = RELEASES_PAGE;
    if (releaseMeta) {
      releaseMeta.textContent = "Android APK & Windows installers on GitHub Releases";
    }
  }
}

loadRelease();
