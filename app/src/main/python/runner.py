"""Entry point called from Kotlin. Always returns a JSON string."""
import json
import os
import re
import sys
import time
import traceback


def run_smoke_test():
    result = {"ok": False, "python": sys.version.split()[0], "steps": []}
    try:
        shim = os.path.join(os.path.dirname(os.path.abspath(__file__)), "kodi_shim")
        if shim not in sys.path:
            sys.path.insert(0, shim)
        result["steps"].append("kodi_shim added to sys.path")

        import xbmc
        import xbmcaddon
        import xbmcvfs
        import xbmcgui  # noqa: F401
        xbmc.log("smoke test start", xbmc.LOGINFO)
        addon = xbmcaddon.Addon("plugin.video.poc")
        addon.setSetting("k", "v")
        result["steps"].append("shim imports OK; Addon setting=%s" % addon.getSetting("k"))
        result["translatePath"] = xbmcvfs.translatePath("special://temp/x")

        import requests
        from bs4 import BeautifulSoup
        r = requests.get("https://example.com", timeout=10)
        title = BeautifulSoup(r.text, "html.parser").title
        result["http"] = {
            "status": r.status_code,
            "title": title.string if title else None,
            "bytes": len(r.content),
        }
        result["steps"].append("HTTP GET OK")
        result["log"] = list(xbmc.log_buffer)
        result["ok"] = True
    except Exception as e:
        result["error"] = "%s: %s" % (type(e).__name__, e)
        result["traceback"] = traceback.format_exc()
    return json.dumps(result, indent=2, ensure_ascii=False)


def get_test_streams():
    """Return JSON list of StreamSource(title, url, quality, headers)."""
    try:
        streams = [
            {
                "title": "Apple bipbop (HLS)",
                "url": "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_ts/master.m3u8",
                "quality": "auto",
                "headers": {"User-Agent": "TvPlayerPoc/1.0"},
            },
            {
                "title": "Mux test (HLS)",
                "url": "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
                "quality": "auto",
                "headers": {},
            },
        ]
        return json.dumps({"ok": True, "streams": streams})
    except Exception as e:
        return json.dumps({"ok": False, "error": str(e), "traceback": traceback.format_exc()})


# ---------------------------------------------------------------------------
# Provider management (config / list / install / delete)
# Config file (providers_config.json): {"disabled": ["ext:my_provider"]}
# Provider id: builtin -> module name, external -> "ext:" + file name without .py
# ---------------------------------------------------------------------------
LOG_TAG = "TVPlayer"

# Secrets in URLs / headers (a resolved TorBox link carries the user's API key as ?token=...). Everything this module
# logs, and everything any plugin prints or logs through stdout/stderr, goes through _mask_secrets first.
_BEARER_RE = re.compile(r"(?i)\bBearer\s+[A-Za-z0-9._~+/=\-]+")
_PARAM_RE = re.compile(
    r"""(?im)(^|[?&#;,\s"'(\[{])"""
    r"""((?:access_|api_|x-api-|auth_|refresh_)?(?:token|key)|apikey|auth|authorization|password|passwd|secret|signature|sig)"""
    r"""("?\s*[=:]\s*"?)([^&\s"'),;\]}]+)""")
_TB7_PATH_RE = re.compile(r"(?i)(tb7\.pl/mojekonto/sciagaj)(/[^\s\"')\],;]*)?")
_DOWNLOAD_TOKEN_RE = re.compile(r"(?i)(download_token\"?\s*[=:]\s*\"?)[^&\s\"'),;\]}]+")


def _mask_secrets(text):
    if not isinstance(text, str) or not text:
        return text
    text = _BEARER_RE.sub("Bearer ***", text)
    text = _TB7_PATH_RE.sub(lambda m: m.group(1) + ("/***" if m.group(2) else ""), text)
    text = _DOWNLOAD_TOKEN_RE.sub(lambda m: m.group(1) + "***", text)
    return _PARAM_RE.sub(lambda m: m.group(1) + m.group(2) + m.group(3) + "***", text)


class _MaskedStream(object):
    """Wraps sys.stdout / sys.stderr (Chaquopy sends both to logcat) so plugin print()s cannot leak a key."""

    def __init__(self, inner):
        self._inner = inner

    def write(self, s):
        if isinstance(s, str):
            self._inner.write(_mask_secrets(s))
            return len(s)
        return self._inner.write(s)

    def __getattr__(self, name):
        return getattr(self._inner, name)


def _install_log_mask():
    for name in ("stdout", "stderr"):
        cur = getattr(sys, name, None)
        if cur is not None and not isinstance(cur, _MaskedStream):
            try:
                setattr(sys, name, _MaskedStream(cur))
            except Exception:
                pass


_install_log_mask()


def _log(msg):
    """Log to Android logcat (tag TVPlayer) when running on device, to stderr otherwise."""
    msg = _mask_secrets(msg)
    try:
        from java import jclass
        jclass("android.util.Log").d(LOG_TAG, "[py] " + msg)
    except Exception:
        sys.stderr.write("[%s][py] %s\n" % (LOG_TAG, msg))


def _log_tb(prefix, tb):
    """Log a (possibly long) traceback line by line (logcat truncates long entries)."""
    for line in tb.rstrip().splitlines():
        _log("%s | %s" % (prefix, line))


def _load_disabled(config_path):
    """Set of disabled provider ids. A broken/unreadable config is LOGGED (not silently ignored)."""
    if not config_path:
        return set()
    try:
        if os.path.isfile(config_path):
            with open(config_path, "r", encoding="utf-8") as f:
                return set(str(x) for x in json.load(f).get("disabled", []))
        _log("config %s does not exist -> nothing disabled" % config_path)
    except Exception as e:
        _log("config %s unreadable (%s: %s) -> nothing disabled!" % (config_path, type(e).__name__, e))
        _log_tb("config", traceback.format_exc())
    return set()


def _is_disabled(disabled, provider_id, *aliases):
    """Canonical id (module name / 'ext:<file>') is authoritative, but tolerate hand-edited configs:
    also match '<id>.py' and, for external providers, the bare file name (without 'ext:')."""
    names = {provider_id, provider_id + ".py"}
    if provider_id.startswith("ext:"):
        names.update((provider_id[4:], provider_id[4:] + ".py"))
    names.update(a for a in aliases if a)
    lowered = {d.lower() for d in disabled}
    return any(n.lower() in lowered for n in names)


def _builtin_names():
    import pkgutil
    import providers as pkg
    return sorted(m.name for m in pkgutil.iter_modules(pkg.__path__)
                  if not m.name.startswith("_") and m.name != "base_provider")


LIBRARY_FILENAMES = ("cineresolvers.py",)


def _is_library(directory, fname):
    """Helper libraries shipped through the repo next to the providers (hidden from the UI, never searched):
    a file starting with '_', 'cineresolvers.py', or any module whose source sets IS_LIBRARY = True."""
    import re
    if fname.startswith("_") or fname in LIBRARY_FILENAMES:
        return True
    try:
        with open(os.path.join(directory, fname), "r", encoding="utf-8") as f:
            return re.search(r"^IS_LIBRARY\s*=\s*True\b", f.read(), re.M) is not None
    except Exception:
        return False


def _expose_libraries(directory):
    """Make helper libraries importable by plugins (`import cineresolvers`): the providers directory goes on sys.path
    (once, appended so it can never shadow stdlib/site-packages), and cached library modules are dropped so that a
    library updated through the repo is re-imported instead of served stale from sys.modules."""
    if not directory or not os.path.isdir(directory):
        return
    d = os.path.abspath(directory)
    if d not in sys.path:
        sys.path.append(d)
    for f in os.listdir(directory):
        if f.endswith(".py") and _is_library(directory, f):
            sys.modules.pop(f[:-3], None)


def _host_filter(directory):
    """cineresolvers.host_disabled(source) from the providers directory (hosts switched off through the repo), or None:
    no library on the device, an old one without that function, or one that fails to import = nothing is filtered."""
    if not directory or not os.path.isfile(os.path.join(directory, "cineresolvers.py")):
        return None
    try:
        import importlib
        mod = sys.modules.get("cineresolvers") or importlib.import_module("cineresolvers")
    except Exception as e:
        _log("find_streams: host filter unavailable (%s)" % type(e).__name__)
        return None
    fn = getattr(mod, "host_disabled", None)
    return fn if callable(fn) else None


def _drop_disabled_hosts(items, host_disabled):
    """(kept, dropped count). A check that raises keeps the source."""
    if host_disabled is None:
        return items, 0
    kept = []
    for item in items:
        try:
            off = bool(host_disabled(item))
        except Exception:
            off = False
        if not off:
            kept.append(item)
    return kept, len(items) - len(kept)


def _external_names(directory):
    if not directory or not os.path.isdir(directory):
        return []
    return sorted(f[:-3] for f in os.listdir(directory)
                  if f.endswith(".py") and not _is_library(directory, f))


def list_providers(external_providers_dir, config_path=None):
    try:
        disabled = _load_disabled(config_path)
        items = [{"id": n, "name": n, "type": "builtin", "filename": n + ".py",
                  "enabled": not _is_disabled(disabled, n), "requires_config": _needs_config(n),
                  "requires_login": _needs_login(n)}
                 for n in _builtin_names()]
        items += [{"id": "ext:" + n, "name": n, "type": "external", "filename": n + ".py",
                   "enabled": not _is_disabled(disabled, "ext:" + n),
                   "requires_config": _needs_config("ext:" + n, external_providers_dir),
                   "requires_login": _needs_login("ext:" + n, external_providers_dir)}
                  for n in _external_names(external_providers_dir)]
        return json.dumps({"ok": True, "providers": items})
    except Exception as e:
        return json.dumps({"ok": False, "error": str(e), "traceback": traceback.format_exc()})


def _needs_config(provider_id, directory=None):
    """A provider that reads login/password declares it by using the module attribute CREDENTIALS (or CREDENTIALS_FILE);
    the UI then shows a gear icon for it. Detected from the source text (the module is not executed)."""
    try:
        if provider_id.startswith("ext:") and directory:
            with open(os.path.join(directory, provider_id[4:] + ".py"), "r", encoding="utf-8") as f:
                return "CREDENTIALS" in f.read()  # CREDENTIALS or CREDENTIALS_FILE
    except Exception:
        pass
    return False


_LOGIN_KEY = None


def _needs_login(provider_id, directory=None):
    """A provider that logs in to its service: it uses CREDENTIALS and its source names a login field ("login",
    "username", "user", "email", "e-mail", "mail") AND a password field ("password", "haslo", "pass") as quoted keys.
    Settings only (e.g. CREDENTIALS["domain"]) = the gear icon without the "wymaga zalogowania" note. From the source
    text only (the module is not executed)."""
    import re
    global _LOGIN_KEY
    if _LOGIN_KEY is None:
        _LOGIN_KEY = (re.compile(r"[\"'](?:login|username|user|email|e-mail|mail)[\"']"),
                      re.compile(r"[\"'](?:password|haslo|pass)[\"']"))
    try:
        if provider_id.startswith("ext:") and directory:
            with open(os.path.join(directory, provider_id[4:] + ".py"), "r", encoding="utf-8") as f:
                src = f.read()
            return "CREDENTIALS" in src and bool(_LOGIN_KEY[0].search(src)) and bool(_LOGIN_KEY[1].search(src))
    except Exception:
        pass
    return False


# ---------------------------------------------------------------------------
# Per-provider credentials (<filesDir>/provider_credentials.json)
# Kept SEPARATE from providers_config.json ("disabled" list). Example:
#   {"my_provider": {"login": "jan", "password": "..."}}
# Runner exposes the file path to providers via the module attribute
# CREDENTIALS_FILE (set before search()/resolve() are invoked).
# ---------------------------------------------------------------------------
CREDENTIALS_FILENAME = "provider_credentials.json"


def _credentials_path_hint(directory):
    """Credential file lives in filesDir: dirname of either the config file path
    (files/providers_config.json) or the external providers dir (files/providers)."""
    if not directory:
        return ""
    return os.path.join(os.path.dirname(os.path.abspath(directory)), CREDENTIALS_FILENAME)


def _read_credentials(credentials_path):
    if not credentials_path or not os.path.isfile(credentials_path):
        return {}
    try:
        with open(credentials_path, "r", encoding="utf-8") as f:
            data = json.load(f)
        return data if isinstance(data, dict) else {}
    except Exception as e:
        _log("credentials %s unreadable (%s: %s)" % (credentials_path, type(e).__name__, e))
        return {}


def get_provider_credentials(provider_id, credentials_path):
    """JSON for the UI (masking the password); always ok:true, empty strings when unset."""
    try:
        entry = _read_credentials(credentials_path).get(provider_id) or {}
        masked = dict(entry)
        if masked.get("password"):
            masked["password_set"] = True
            masked["password"] = ""
        else:
            masked["password_set"] = False
        return json.dumps({"ok": True, "credentials": masked}, ensure_ascii=False)
    except Exception as e:
        return json.dumps({"ok": False, "error": str(e), "traceback": traceback.format_exc()})


def set_provider_credentials(provider_id, login, password, credentials_path):
    """Save (or clear, when both empty) login/password for a provider. Atomic write."""
    try:
        data = _read_credentials(credentials_path)
        if not login and not password:
            data.pop(provider_id, None)
            removed = True
        else:
            prev = data.get(provider_id) or {}
            entry = {"login": str(login or "")}
            # empty password keeps the previously stored one (UI sends masked field back)
            entry["password"] = str(password) if password else prev.get("password", "")
            data[provider_id] = entry
            removed = False
        if credentials_path:
            os.makedirs(os.path.dirname(credentials_path), exist_ok=True)
            tmp = credentials_path + ".tmp"
            with open(tmp, "w", encoding="utf-8") as f:
                json.dump(data, f, ensure_ascii=False, indent=1)
            os.replace(tmp, credentials_path)
        _log("set_provider_credentials id=%r removed=%s (login=%r)" % (provider_id, removed, login))
        return json.dumps({"ok": True, "removed": removed})
    except Exception as e:
        return json.dumps({"ok": False, "error": str(e), "traceback": traceback.format_exc()})


def set_provider_enabled(provider_id, enabled, config_path):
    try:
        disabled = _load_disabled(config_path)
        if enabled:
            disabled.discard(provider_id)
        else:
            disabled.add(provider_id)
        tmp = config_path + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump({"disabled": sorted(disabled)}, f)
        os.replace(tmp, config_path)  # atomic: a concurrent reader never sees a half-written file
        _log("set_provider_enabled id=%r enabled=%s -> disabled=%s" % (provider_id, bool(enabled), sorted(disabled)))
        return json.dumps({"ok": True, "id": provider_id, "enabled": bool(enabled)})
    except Exception as e:
        return json.dumps({"ok": False, "error": str(e), "traceback": traceback.format_exc()})


def _safe_filename(name):
    import re
    base = os.path.basename(name or "")
    if not re.match(r"^[A-Za-z0-9_][A-Za-z0-9_.-]*\.py$", base) or ".." in base:
        raise ValueError("invalid provider filename: %r (need [A-Za-z0-9_.-]+.py)" % name)
    return base


MAX_PROVIDER_BYTES = 512 * 1024


def install_provider_from_url(url, external_providers_dir):
    """Download a .py provider from url, syntax-check it (compile only, never executed here), save it."""
    try:
        from urllib.parse import urlparse
        import requests
        if urlparse(url).scheme != "https":
            raise ValueError("only https:// URLs are allowed (plain http can be modified in transit)")
        fname = _safe_filename(urlparse(url).path)
        r = requests.get(url, timeout=15, headers={"User-Agent": "TvPlayerPoc/1.0"})
        r.raise_for_status()
        if len(r.content) > MAX_PROVIDER_BYTES:
            raise ValueError("file too large (%d bytes)" % len(r.content))
        source = r.content.decode("utf-8")
        compile(source, fname, "exec")
        os.makedirs(external_providers_dir, exist_ok=True)
        existed = os.path.exists(os.path.join(external_providers_dir, fname))
        with open(os.path.join(external_providers_dir, fname), "w", encoding="utf-8") as f:
            f.write(source)
        return json.dumps({"ok": True, "filename": fname, "replaced": existed, "bytes": len(source)})
    except SyntaxError as e:
        return json.dumps({"ok": False, "error": "SyntaxError: %s (line %s)" % (e.msg, e.lineno)})
    except Exception as e:
        return json.dumps({"ok": False, "error": "%s: %s" % (type(e).__name__, e),
                           "traceback": traceback.format_exc()})


def install_provider_from_text(filename, source, external_providers_dir):
    """Same checks as install_provider_from_url, for source already downloaded by the app (repo.json flow).
    Compile-only validation (never executed here); atomic write; overwrites a file of the same name."""
    try:
        fname = _safe_filename(filename)
        if len(source.encode("utf-8")) > MAX_PROVIDER_BYTES:
            raise ValueError("file too large")
        compile(source, fname, "exec")
        os.makedirs(external_providers_dir, exist_ok=True)
        target = os.path.join(external_providers_dir, fname)
        existed = os.path.exists(target)
        tmp = target + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            f.write(source)
        os.replace(tmp, target)
        return json.dumps({"ok": True, "filename": fname, "replaced": existed})
    except SyntaxError as e:
        return json.dumps({"ok": False, "error": "SyntaxError: %s (line %s)" % (e.msg, e.lineno)})
    except Exception as e:
        return json.dumps({"ok": False, "error": "%s: %s" % (type(e).__name__, e)})


def _write_json_atomic(path, data):
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=1)
    os.replace(tmp, path)


def delete_provider(filename, external_providers_dir, config_path=None, credentials_path=None):
    """Delete an external provider file and forget its "disabled" flag and stored credentials."""
    try:
        fname = _safe_filename(filename)
        path = os.path.join(external_providers_dir, fname)
        if not os.path.isfile(path):
            raise FileNotFoundError(fname)
        os.remove(path)
        name = fname[:-3]
        if config_path and os.path.isfile(config_path):
            disabled = _load_disabled(config_path)
            left = {d for d in disabled if not _is_disabled({d}, "ext:" + name)}
            if left != disabled:
                _write_json_atomic(config_path, {"disabled": sorted(left)})
        if credentials_path and os.path.isfile(credentials_path):
            creds = _read_credentials(credentials_path)
            if creds.pop(name, None) is not None:
                _write_json_atomic(credentials_path, creds)
        return json.dumps({"ok": True, "filename": fname})
    except Exception as e:
        return json.dumps({"ok": False, "error": "%s: %s" % (type(e).__name__, e)})


# ---------------------------------------------------------------------------
# Dynamic providers
# ---------------------------------------------------------------------------
PROVIDER_TIMEOUT = 10  # seconds, shared deadline for all providers (they run in parallel)
REQUESTS_DEFAULT_TIMEOUT = 8  # seconds, applied to every `requests` call made without an explicit timeout


def _install_requests_default_timeout():
    """Python threads cannot be killed: a provider stuck in requests.get() without a timeout would keep its
    worker thread (and the connection) alive forever after find_streams() gave up on it. Give every
    `requests` call that has no timeout a default one, so stuck providers end on their own."""
    try:
        import requests
    except Exception:
        return
    if getattr(requests.Session.request, "_cineo_default_timeout", False):
        return
    original = requests.Session.request

    def request(self, method, url, **kwargs):
        if kwargs.get("timeout") is None:
            kwargs["timeout"] = REQUESTS_DEFAULT_TIMEOUT
        return original(self, method, url, **kwargs)

    request._cineo_default_timeout = True
    requests.Session.request = request


def _load_builtin_providers(errors, skip=(), skipped=None, credentials_path=None):
    import importlib
    import pkgutil
    import providers as pkg
    found = []
    for mod in pkgutil.iter_modules(pkg.__path__):
        if mod.name.startswith("_") or mod.name == "base_provider":
            continue
        if _is_disabled(skip, mod.name):
            if skipped is not None:
                skipped.append(mod.name)
            continue
        try:
            found.append((mod.name, importlib.import_module("providers." + mod.name)))
        except Exception as e:
            errors.append({"provider": mod.name, "error": "load: %s: %s" % (type(e).__name__, e),
                           "traceback": traceback.format_exc()})
    for name, mod in found:
        _expose_credentials(mod, credentials_path, name)
    return found


def _load_external_providers(directory, errors, skip=(), skipped=None, credentials_path=None):
    import importlib.util
    found = []
    if not directory or not os.path.isdir(directory):
        return found
    _expose_libraries(directory)
    for fname in sorted(os.listdir(directory)):
        if not fname.endswith(".py") or _is_library(directory, fname):
            continue
        name = fname[:-3]
        if _is_disabled(skip, "ext:" + name):
            if skipped is not None:
                skipped.append("ext:" + name)
            continue
        try:
            spec = importlib.util.spec_from_file_location("ext_provider_" + name, os.path.join(directory, fname))
            mod = importlib.util.module_from_spec(spec)
            spec.loader.exec_module(mod)
            found.append(("ext:" + name, mod))
        except Exception as e:
            errors.append({"provider": "ext:" + name, "error": "load: %s: %s" % (type(e).__name__, e),
                           "traceback": traceback.format_exc()})
    for name, mod in found:
        _expose_credentials(mod, credentials_path, name)
    return found


# In-memory credentials supplied by the app at run time (e.g. the TorBox key from the encrypted store): never written
# to disk and never logged. Looked up under the module name, like provider_credentials.json.
_RUNTIME_CREDENTIALS = {}


def set_runtime_credentials(provider_id, login, password, tmdb_key="", domain="", max_quality=0):
    """Keeps (or, for an empty password, forgets) a provider's credentials in memory only.
    Optional tmdb_key (the app's own TMDb key, for plugins that search by English titles) goes to CREDENTIALS["tmdb_key"].
    Optional max_quality (e.g. 1080: the user hid 4K sources) goes to CREDENTIALS["max_quality"]; 0 = no limit."""
    if password:
        entry = {"login": login or "", "password": password}
        if tmdb_key:
            entry["tmdb_key"] = tmdb_key
        if domain:
            entry["domain"] = domain
        if max_quality:
            entry["max_quality"] = int(max_quality)
        _RUNTIME_CREDENTIALS[provider_id] = entry
    else:
        _RUNTIME_CREDENTIALS.pop(provider_id, None)
    return json.dumps({"ok": True})


def check_login(provider_id, external_providers_dir):
    """ONE login attempt through the plugin's own _login() with the credentials pushed in memory. No retry here.
    result: "ok" | "rejected" (plugin refused / empty credentials) | "unavailable" (network etc.) | "unsupported".
    Never returns or logs messages (they could repeat user input)."""
    try:
        mod = _load_provider_module(provider_id, external_providers_dir)
        _expose_credentials(mod, None, provider_id)
        fn = getattr(mod, "_login", None)
        if not callable(fn):
            return json.dumps({"ok": True, "result": "unsupported"})
        try:
            fn()
            return json.dumps({"ok": True, "result": "ok"})
        except ValueError:
            return json.dumps({"ok": True, "result": "rejected"})
        except Exception as e:
            _log("check_login %s: %s" % (provider_id, type(e).__name__))
            return json.dumps({"ok": True, "result": "unavailable"})
    except Exception as e:
        return json.dumps({"ok": False, "error": type(e).__name__})


def _expose_credentials(mod, credentials_path, provider_id=None):
    """Providers read login/password through module attributes (optional; modules that don't use them are
    unaffected):
      CREDENTIALS      - dict with ONLY this provider's entry ({"login": ..., "password": ...} or {}); preferred
      CREDENTIALS_FILE - path of the shared credentials file (kept for older providers)"""
    if credentials_path:
        try:
            setattr(mod, "CREDENTIALS_FILE", credentials_path)
            key = (provider_id or "")[4:] if (provider_id or "").startswith("ext:") else (provider_id or "")
            entry = _read_credentials(credentials_path).get(key) if key else None
            setattr(mod, "CREDENTIALS", dict(entry) if isinstance(entry, dict) else {})
        except Exception:
            pass
    key = (provider_id or "")[4:] if (provider_id or "").startswith("ext:") else (provider_id or "")
    if key in _RUNTIME_CREDENTIALS:
        try:
            setattr(mod, "CREDENTIALS", dict(_RUNTIME_CREDENTIALS[key]))
        except Exception:
            pass


def _resolve_search(mod):
    cls = getattr(mod, "Provider", None)
    if cls is not None:
        return cls().search
    fn = getattr(mod, "search", None)
    if callable(fn):
        return fn
    raise AttributeError("module has neither Provider class nor search()")


def _normalize_subtitles(raw):
    """Optional `subtitles`: list of {"url", "lang", "label"} (external .vtt). Invalid / empty entries are dropped."""
    out = []
    if not isinstance(raw, (list, tuple)):
        return out
    for t in raw:
        if not isinstance(t, dict):
            continue
        url = str(t.get("url") or "").strip()
        if not url.lower().startswith(("http://", "https://")):
            continue
        lang = str(t.get("lang") or "").strip()
        out.append({"url": url, "lang": lang, "label": str(t.get("label") or "").strip() or lang})
    return out


# allowed values of the optional `stream_type` of a source (anything else is dropped)
_STREAM_TYPES = ("hls", "dash", "progressive")


def _normalize(item, provider_name, provider_id=None):
    url = item.get("url")
    if not url:
        raise ValueError("source without url: %r" % (item,))
    h = item.get("headers") or {}
    out = {
        "title": str(item.get("title", "")),
        "url": str(url),
        "quality": str(item.get("quality", "")),
        "language": str(item.get("language", "")),
        "host": str(item.get("host", "")),
        "provider": str(item.get("provider") or provider_name),
        "headers": {str(k): str(v) for k, v in dict(h).items()},
        "needs_resolve": bool(item.get("needs_resolve", False)),
        "resolve_data": dict(item.get("resolve_data") or {}),
        "subtitles": _normalize_subtitles(item.get("subtitles")),
        # optional, from the provider: size text ("9,74 GB") shown on the row; owned=False = pressing it buys / downloads the file (the app asks first)
        "size": str(item.get("size") or "").strip(),
        # added by the runner (not part of the provider contract): module id used by resolve_stream()
        "provider_id": provider_id or provider_name,
    }
    if isinstance(item.get("owned"), bool):
        out["owned"] = item["owned"]
    # optional extra fields, only these and only of a simple type; the reserved fields above are never taken from
    # the provider as is (an unknown key is dropped): multi_audio = several audio tracks (MULTi / Dual Audio),
    # stream_type = how the player should open the URL
    if isinstance(item.get("multi_audio"), bool):
        out["multi_audio"] = item["multi_audio"]
    st = item.get("stream_type")
    if isinstance(st, str) and st.strip().lower() in _STREAM_TYPES:
        out["stream_type"] = st.strip().lower()
    return out


def transfer_info(provider_id, external_providers_dir, timeout=6):
    """Optional plugin function transfer_info() -> remaining transfer in GB (number, "12,5" or {"remaining_gb": ..}).
    Called with a time limit; no function, an error, a timeout or an unreadable answer = no data (remaining_gb null). Always JSON."""
    from concurrent.futures import ThreadPoolExecutor, TimeoutError as FutTimeout

    def _num(v):
        if isinstance(v, dict):
            v = v.get("remaining_gb", v.get("remaining"))
        if isinstance(v, bool) or v is None:
            return None
        try:
            x = float(str(v).strip().replace(",", ".")) if not isinstance(v, (int, float)) else float(v)
        except Exception:
            return None
        return x if x >= 0 else None

    try:
        mod = _load_provider_module(provider_id, external_providers_dir)
        _expose_credentials(mod, None, provider_id)
        fn = getattr(mod, "transfer_info", None)
        if not callable(fn):
            return json.dumps({"ok": True, "remaining_gb": None})
        executor = ThreadPoolExecutor(max_workers=1)
        fut = executor.submit(fn)
        try:
            val = fut.result(timeout=timeout)
        except FutTimeout:
            fut.cancel()
            return json.dumps({"ok": True, "remaining_gb": None})
        finally:
            executor.shutdown(wait=False)
        return json.dumps({"ok": True, "remaining_gb": _num(val)})
    except Exception as e:
        _log("transfer_info %s: %s" % (provider_id, type(e).__name__))
        return json.dumps({"ok": True, "remaining_gb": None})


def _episode_kwargs(search, season, episode):
    """season/episode are OPTIONAL: they are passed only to providers whose search() accepts them
    (named parameters `season` / `episode`, or **kwargs). Older providers keep the 6-argument contract."""
    if season is None and episode is None:
        return {}
    import inspect
    try:
        params = inspect.signature(search).parameters
    except (TypeError, ValueError):
        return {}
    if any(p.kind == p.VAR_KEYWORD for p in params.values()):
        return {"season": season, "episode": episode}
    kw = {}
    if "season" in params:
        kw["season"] = season
    if "episode" in params:
        kw["episode"] = episode
    return kw


def _language_kwargs(search, original_language):
    """original_language (TMDb, e.g. "pl") is OPTIONAL: passed only to providers whose search() has a parameter of that
    name. Other providers keep their contract (no **kwargs guessing)."""
    if not original_language:
        return {}
    import inspect
    try:
        params = inspect.signature(search).parameters
    except (TypeError, ValueError):
        return {}
    return {"original_language": str(original_language)} if "original_language" in params else {}


EPISODE_INFO_FIELDS = ("episode_title", "episode_title_en", "air_date")


def _episode_info_kwargs(search, info):
    """Optional episode title (PL), English title and air date (YYYY-MM-DD) for providers that check the episode
    by title. Passed ONLY to a search() that names the field explicitly: **kwargs alone is not enough, because
    several providers forward **kwargs to a method that does not take these fields."""
    info = {k: v for k, v in (info or {}).items() if k in EPISODE_INFO_FIELDS and v}
    if not info:
        return {}
    import inspect
    try:
        params = inspect.signature(search).parameters
    except (TypeError, ValueError):
        return {}
    return {k: v for k, v in info.items()
            if k in params and params[k].kind in (params[k].POSITIONAL_OR_KEYWORD, params[k].KEYWORD_ONLY)}


def _timed_search(search, args, kwargs=None):
    """Run one provider's search; returns (items, elapsed_seconds). Runs inside the worker thread."""
    t0 = time.time()
    items = search(*args, **(kwargs or {}))
    return items, time.time() - t0


def find_streams(tmdb_id, imdb_id, title, original_title, year, media_type, external_providers_dir,
                 config_path=None, season=None, episode=None, only=None, original_language=None,
                 episode_title=None, episode_title_en=None, air_date=None):
    """Run all providers (built-in + external dir) in parallel; always returns JSON.

    media_type: "movie" or "tv". original_language (TMDb, optional) goes only to providers whose search() has that
    parameter. For "tv", optional season/episode (ints) are passed to providers whose
    search() accepts them; every returned source carries `episode_aware` (False = the provider ignored
    season/episode, so its sources are not guaranteed to be for that episode).
    Optional episode_title / episode_title_en / air_date go only to providers that name them (see _episode_info_kwargs)."""
    from concurrent.futures import ThreadPoolExecutor, wait
    result = {"ok": False, "streams": [], "errors": [], "providers": [], "skipped": []}
    t_start = time.time()
    try:
        _log("find_streams: tmdb_id=%r imdb_id=%r title=%r original_title=%r year=%r media_type=%r season=%r episode=%r original_language=%r"
             % (tmdb_id, imdb_id, title, original_title, year, media_type, season, episode, original_language))
        ep_info = {"episode_title": episode_title, "episode_title_en": episode_title_en, "air_date": air_date}
        if any(ep_info.values()):
            _log("find_streams: episode_title=%r episode_title_en=%r air_date=%r"
                 % (episode_title, episode_title_en, air_date))
        _log("find_streams: external_providers_dir=%r config_path=%r" % (external_providers_dir, config_path))
        errors = result["errors"]
        skipped = result["skipped"]
        _install_requests_default_timeout()
        disabled = _load_disabled(config_path)
        _log("find_streams: disabled in config = %s" % sorted(disabled))
        _log("find_streams: builtin available = %s" % _builtin_names())
        _log("find_streams: external files = %s" % _external_names(external_providers_dir))
        credentials_path = _credentials_path_hint(config_path or external_providers_dir)
        _log("find_streams: credentials file = %r (exists=%s)"
             % (credentials_path, os.path.isfile(credentials_path or "")))
        mods = (_load_builtin_providers(errors, disabled, skipped, credentials_path)
                + _load_external_providers(external_providers_dir, errors, disabled, skipped, credentials_path))
        if only:  # optional: comma-separated provider ids, used to search again just for those
            wanted = set(x for x in str(only).split(",") if x)
            mods = [(n, m) for n, m in mods if n in wanted]
        result["providers"] = [n for n, _ in mods]
        _log("find_streams: running providers = %s" % result["providers"])
        _log("find_streams: SKIPPED (disabled) = %s" % skipped)
        for e in errors:
            _log("find_streams: load error %s: %s" % (e["provider"], e["error"]))
            if e.get("traceback"):
                _log_tb("load " + e["provider"], e["traceback"])

        executor = ThreadPoolExecutor(max_workers=max(1, len(mods)))
        futures = {}
        args = (tmdb_id, imdb_id, title, original_title, year, media_type)
        aware = {}
        for name, mod in mods:
            try:
                search = _resolve_search(mod)
            except Exception as e:
                errors.append({"provider": name, "error": "%s: %s" % (type(e).__name__, e)})
                _log("find_streams: %s has no search(): %s" % (name, e))
                continue
            kwargs = _episode_kwargs(search, season, episode)
            if kwargs:
                extra = _episode_info_kwargs(search, ep_info)
                if extra:
                    kwargs.update(extra)
                    _log("find_streams: %s RECEIVES episode info (%s)" % (name, sorted(extra)))
            aware[name] = bool(kwargs) or (season is None and episode is None)
            kwargs.update(_language_kwargs(search, original_language))
            if season is not None or episode is not None:
                _log("find_streams: %s %s season/episode (%s)" % (name, "RECEIVES" if kwargs else "ignores", sorted(kwargs)))
            futures[executor.submit(_timed_search, search, args, kwargs)] = name

        done, not_done = wait(list(futures), timeout=PROVIDER_TIMEOUT)
        host_disabled = _host_filter(external_providers_dir)
        for fut in done:
            name = futures[fut]
            try:
                items, elapsed = fut.result()
                items = items or []
                normalized = []
                for item in items:
                    norm = _normalize(item, name, name)
                    norm["episode_aware"] = aware.get(name, True)
                    normalized.append(norm)
                normalized, dropped = _drop_disabled_hosts(normalized, host_disabled)
                if dropped:
                    _log("find_streams: provider %s: %d sources dropped (disabled host)" % (name, dropped))
                result["streams"].extend(normalized)
                _log("find_streams: provider %s -> %d sources in %.2fs" % (name, len(items), elapsed))
            except Exception as e:
                tb = traceback.format_exc()
                errors.append({"provider": name, "error": "%s: %s" % (type(e).__name__, e), "traceback": tb})
                _log("find_streams: provider %s FAILED: %s: %s" % (name, type(e).__name__, e))
                _log_tb("search " + name, tb)
        for fut in not_done:
            fut.cancel()
            errors.append({"provider": futures[fut], "error": "timeout after %ss" % PROVIDER_TIMEOUT})
            _log("find_streams: provider %s TIMEOUT after %ss" % (futures[fut], PROVIDER_TIMEOUT))
        executor.shutdown(wait=False)
        result["ok"] = True
        _log("find_streams: done, %d sources, %d errors, %d skipped, %.2fs total"
             % (len(result["streams"]), len(errors), len(skipped), time.time() - t_start))
    except Exception as e:
        result["error"] = "%s: %s" % (type(e).__name__, e)
        result["traceback"] = traceback.format_exc()
        _log("find_streams: UNEXPECTED ERROR %s" % result["error"])
        _log_tb("find_streams", result["traceback"])
    return json.dumps(result, ensure_ascii=False)


# ---------------------------------------------------------------------------
# Step 2: resolve
# ---------------------------------------------------------------------------
def _load_provider_module(provider_id, external_providers_dir):
    import importlib
    import importlib.util
    if provider_id.startswith("ext:"):
        name = provider_id[4:]
        path = os.path.join(external_providers_dir or "", _safe_filename(name + ".py"))
        _expose_libraries(external_providers_dir)
        if not os.path.isfile(path):
            raise FileNotFoundError("external provider not found: %s" % provider_id)
        spec = importlib.util.spec_from_file_location("ext_provider_" + name, path)
        mod = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(mod)
        return mod
    if provider_id not in _builtin_names():
        raise FileNotFoundError("builtin provider not found: %s" % provider_id)
    return importlib.import_module("providers." + provider_id)


def _resolve_fn(mod):
    cls = getattr(mod, "Provider", None)
    if cls is not None and callable(getattr(cls, "resolve", None)):
        return cls().resolve
    fn = getattr(mod, "resolve", None)
    if callable(fn):
        return fn
    return lambda source: source


def resolve_stream(provider_name, source_json, external_providers_dir, timeout=10):
    """Step 2: resolve a needs_resolve source into the final StreamSource. Always returns JSON.

    provider_name = provider id (builtin module name or "ext:<file>"), i.e. source["provider_id"].
    """
    from concurrent.futures import ThreadPoolExecutor, TimeoutError as FutTimeout
    try:
        source = json.loads(source_json) if isinstance(source_json, str) else dict(source_json)
        _log("resolve_stream: provider=%r timeout=%ss title=%r url=%r resolve_data=%r"
             % (provider_name, timeout, source.get("title"), source.get("url"), source.get("resolve_data")))
        t0 = time.time()
        mod = _load_provider_module(provider_name, external_providers_dir)
        _install_requests_default_timeout()
        _expose_credentials(mod, _credentials_path_hint(external_providers_dir), provider_name)
        fn = _resolve_fn(mod)
        executor = ThreadPoolExecutor(max_workers=1)
        fut = executor.submit(fn, dict(source))
        try:
            resolved = fut.result(timeout=timeout)
        except FutTimeout:
            fut.cancel()
            _log("resolve_stream: provider %s TIMEOUT after %ss" % (provider_name, timeout))
            return json.dumps({"ok": False, "error": "Timeout: resolve trwał dłużej niż %ss" % timeout})
        finally:
            executor.shutdown(wait=False)
        if not isinstance(resolved, dict):
            raise TypeError("resolve() must return a dict, got %s" % type(resolved).__name__)
        merged = dict(source)
        merged.update(resolved)
        final = _normalize(merged, merged.get("provider") or provider_name, provider_name)
        final["needs_resolve"] = False
        _log("resolve_stream: provider %s OK in %.2fs -> url=%r quality=%r header_keys=%s"
             % (provider_name, time.time() - t0, final["url"], final["quality"], sorted(final["headers"])))
        return json.dumps({"ok": True, "source": final}, ensure_ascii=False)
    except Exception as e:
        tb = traceback.format_exc()
        _log("resolve_stream: provider %s FAILED: %s: %s" % (provider_name, type(e).__name__, e))
        _log_tb("resolve " + str(provider_name), tb)
        return json.dumps({"ok": False, "error": "%s: %s" % (type(e).__name__, e), "traceback": tb})
