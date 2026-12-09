/**
 * Centralized configuration — all URLs, keys, and constants in one place.
 */

// --- GitHub ---
export const RELEASES_URL = 'https://github.com/milimyname/taijobi/releases';
export const GITHUB_RELEASES_API = 'https://api.github.com/repos/milimyname/taijobi/releases';

// --- LocalStorage keys ---
// Left over from sync (sync.taijobi.com, retired 2026-12-09): deleted on boot,
// because the sync key could decrypt the server's copy.
export const LS_RETIRED_SYNC = [
	'taijobi_sync_key',
	'taijobi_sync_last_ts',
	'taijobi_key_backed_up'
];
export const LS_LAST_VERSION = 'taijobi-last-version';
// Version the user was running when they dismissed the update banner. Suppresses
// the banner on subsequent loads until APP_VERSION changes (i.e. the update
// actually got applied) or a different update is detected.
export const LS_DISMISSED_VERSION = 'taijobi-update-dismissed';
export const LS_CHANGELOG = 'taijobi_changelog';
export const LS_THEME = 'taijobi_theme';
export const LS_ONBOARDED = 'taijobi_onboarded';
export const LS_SEARCH_HISTORY = 'taijobi_search_history';
export const LS_FEATURES = 'taijobi_features';
export const LS_SQL_HISTORY = 'taijobi_sql_history';
export const LS_DEVTOOLS = 'taijobi_devtools';
export const LS_RECENT_CHARS = 'taijobi_recent_chars';
export const LS_LAST_ROUTE = 'taijobi_last_route';
// JSON-encoded array of dict kinds ('zh' | 'en' | 'de') the user has
// successfully installed. The truthful source is OPFS + WASM loaded state,
// but a write-on-success marker lets us notice when a kind that *should*
// be installed isn't loaded — i.e. the download was interrupted and OPFS
// lost the file in flight. Without this, an aborted update silently leaves
// the user dictionary-less and the banner stays hidden.
export const LS_INSTALLED_DICTS = 'taijobi_installed_dicts';

// --- SessionStorage keys ---
export const SS_DRILL_SESSION = 'taijobi_drill_session';
export const SS_BOOTED = 'taijobi_session_booted';

// --- Feature flags ---
// Map of flag key → default enabled state. Empty by default; add entries
// when you want to dark-launch something (e.g. an experimental drill mode).
// The DevTools Flags tab renders a toggle for every key listed here.
export const DEFAULT_FEATURES: Record<string, boolean> = {};
