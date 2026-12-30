const status = document.querySelector("#release-status");
const button = document.querySelector("#download-button");
const releaseApi = "https://api.github.com/repos/notgamermx/mymusic/releases/latest";

async function loadLatestRelease() {
  try {
    const response = await fetch(releaseApi, { headers: { Accept: "application/vnd.github+json" } });
    if (!response.ok) throw new Error("No published release found yet.");
    const release = await response.json();
    const apk = (release.assets || []).find(asset => asset.name.toLowerCase().endsWith(".apk"));
    if (!apk) throw new Error("The latest release does not contain an APK yet.");
    button.href = apk.browser_download_url;
    button.textContent = "Download APK ↓";
    status.textContent = `Latest version: ${release.tag_name} · ${(apk.size / 1024 / 1024).toFixed(1)} MB`;
  } catch (error) {
    status.textContent = "The APK is not published yet. Check GitHub Releases for availability.";
    button.href = "https://github.com/notgamermx/mymusic/releases";
    button.textContent = "View releases ↗";
  }
}
loadLatestRelease();