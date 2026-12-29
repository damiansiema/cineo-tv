"""Tests for app/src/main/python/runner.py (no Android needed).

Run from the repository root with Python 3.11:
    python -m pytest tests
"""
import json
import os
import sys

import pytest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "python"))
import runner  # noqa: E402

@pytest.fixture(autouse=True)
def _isolate_import_state():
    """The runner puts the providers dir on sys.path; keep each test's temp dir (and library modules) from leaking."""
    path, mods = list(sys.path), set(sys.modules)
    yield
    sys.path[:] = path
    for m in set(sys.modules) - mods:
        del sys.modules[m]


GOOD = "def search(tmdb_id, imdb_id, title, original_title, year, media_type):\n    return []\n"


def test_install_from_url_rejects_plain_http(tmp_path):
    res = json.loads(runner.install_provider_from_url("http://example.com/p.py", str(tmp_path)))
    assert res["ok"] is False
    assert "https" in res["error"]


def test_install_from_text_rejects_bad_name_and_syntax(tmp_path):
    # a path is reduced to its file name, so nothing can be written outside the providers directory
    pdir = tmp_path / "providers"
    assert json.loads(runner.install_provider_from_text("../evil.py", GOOD, str(pdir)))["filename"] == "evil.py"
    assert (pdir / "evil.py").exists() and not (tmp_path / "evil.py").exists()
    assert not json.loads(runner.install_provider_from_text("a..b.py", GOOD, str(tmp_path)))["ok"]
    assert not json.loads(runner.install_provider_from_text(".hidden.py", GOOD, str(tmp_path)))["ok"]
    res = json.loads(runner.install_provider_from_text("broken.py", "def (:", str(tmp_path)))
    assert not res["ok"] and "SyntaxError" in res["error"]


def test_delete_cleans_config_and_credentials(tmp_path):
    pdir = tmp_path / "providers"
    config = tmp_path / "providers_config.json"
    creds = tmp_path / "provider_credentials.json"
    assert json.loads(runner.install_provider_from_text("a.py", GOOD, str(pdir)))["ok"]
    config.write_text(json.dumps({"disabled": ["ext:a", "ext:b"]}))
    creds.write_text(json.dumps({"a": {"login": "x", "password": "y"}, "b": {"login": "z"}}))

    res = json.loads(runner.delete_provider("a.py", str(pdir), str(config), str(creds)))

    assert res["ok"]
    assert not (pdir / "a.py").exists()
    assert json.loads(config.read_text())["disabled"] == ["ext:b"]
    assert json.loads(creds.read_text()) == {"b": {"login": "z"}}


def test_provider_gets_only_its_own_credentials(tmp_path):
    pdir = tmp_path / "providers"
    creds = tmp_path / "provider_credentials.json"
    src = ("def search(tmdb_id, imdb_id, title, original_title, year, media_type):\n"
           "    return [{'title': 'x', 'url': 'https://e/' + CREDENTIALS.get('login', '-')}]\n")
    runner.install_provider_from_text("a.py", src, str(pdir))
    creds.write_text(json.dumps({"a": {"login": "jan", "password": "p"}, "b": {"login": "other"}}))

    res = json.loads(runner.find_streams(1, None, "T", "T", 2000, "movie", str(pdir),
                                         str(tmp_path / "providers_config.json")))

    assert res["ok"], res
    assert [s["url"] for s in res["streams"]] == ["https://e/jan"]


def test_requests_get_default_timeout(monkeypatch):
    requests = pytest.importorskip("requests")
    seen = {}

    def fake_request(self, method, url, **kwargs):
        seen["timeout"] = kwargs.get("timeout")
        return None

    monkeypatch.setattr(requests.Session, "request", fake_request)
    runner._install_requests_default_timeout()
    requests.Session().get("https://example.invalid")
    assert seen["timeout"] == runner.REQUESTS_DEFAULT_TIMEOUT
    requests.Session().get("https://example.invalid", timeout=3)
    assert seen["timeout"] == 3


def test_episode_kwargs_only_for_aware_providers():
    def old(tmdb_id, imdb_id, title, original_title, year, media_type):
        pass

    def new(tmdb_id, imdb_id, title, original_title, year, media_type, season=None, episode=None):
        pass

    assert runner._episode_kwargs(old, 1, 2) == {}
    assert runner._episode_kwargs(new, 1, 2) == {"season": 1, "episode": 2}


def test_episode_info_kwargs_only_for_named_fields():
    info = {"episode_title": "Proszony obiad", "episode_title_en": "Dinner Party", "air_date": "2008-04-10"}

    def old(tmdb_id, imdb_id, title, original_title, year, media_type, season=None, episode=None):
        pass

    def forwarding(*args, **kwargs):   # forwards **kwargs to a method that would reject unknown fields
        pass

    def title_only(tmdb_id, imdb_id, title, original_title, year, media_type, season=None, episode=None,
                   episode_title=None):
        pass

    def full(tmdb_id, imdb_id, title, original_title, year, media_type, season=None, episode=None,
             episode_title=None, episode_title_en=None, air_date=None):
        pass

    assert runner._episode_info_kwargs(old, info) == {}
    assert runner._episode_info_kwargs(forwarding, info) == {}
    assert runner._episode_info_kwargs(title_only, info) == {"episode_title": "Proszony obiad"}
    assert runner._episode_info_kwargs(full, info) == info
    assert runner._episode_info_kwargs(full, {"episode_title": None, "episode_title_en": "", "air_date": None}) == {}


def test_find_streams_passes_episode_info_only_to_aware_providers(tmp_path):
    pdir = tmp_path / "providers"
    aware = ("def search(tmdb_id, imdb_id, title, original_title, year, media_type, season=None, episode=None,\n"
             "           episode_title=None, episode_title_en=None, air_date=None):\n"
             "    return [{'title': '%s|%s|%s|%s|%s' % (season, episode, episode_title, episode_title_en, air_date),\n"
             "             'url': 'https://e/a'}]\n")
    old = ("def search(tmdb_id, imdb_id, title, original_title, year, media_type, season=None, episode=None):\n"
           "    return [{'title': 'old %s %s' % (season, episode), 'url': 'https://e/b'}]\n")
    runner.install_provider_from_text("aware.py", aware, str(pdir))
    runner.install_provider_from_text("old.py", old, str(pdir))

    res = json.loads(runner.find_streams(2316, "tt0386676", "The Office", "The Office", 2005, "tv", str(pdir),
                                         str(tmp_path / "providers_config.json"), 4, 9, None, None,
                                         "Proszony obiad", "Dinner Party", "2008-04-10"))

    assert res["ok"], res
    titles = sorted(s["title"] for s in res["streams"])
    assert titles == ["4|9|Proszony obiad|Dinner Party|2008-04-10", "old 4 9"]

    # without episode info (old app): unchanged behaviour
    res = json.loads(runner.find_streams(2316, None, "The Office", "The Office", 2005, "tv", str(pdir),
                                         str(tmp_path / "providers_config.json"), 4, 9))
    assert sorted(s["title"] for s in res["streams"]) == ["4|9|None|None|None", "old 4 9"]


def test_helper_libraries_install_but_stay_hidden(tmp_path):
    pdir = tmp_path / "providers"
    cfg = str(tmp_path / "providers_config.json")
    boom = "raise RuntimeError('library must never be loaded as a provider')\n"
    for name, src in (("cineresolvers.py", boom), ("_helper.py", boom),
                      ("flagged.py", "IS_LIBRARY = True\n" + boom), ("real.py", GOOD)):
        res = json.loads(runner.install_provider_from_text(name, src, str(pdir)))
        assert res["ok"], (name, res)   # all pass install validation and are written
        assert (pdir / name).exists()

    ids = [p["id"] for p in json.loads(runner.list_providers(str(pdir), cfg))["providers"] if p["type"] == "external"]
    assert ids == ["ext:real"]          # libraries are not listed (so not counted in the UI either)

    res = json.loads(runner.find_streams(1, None, "T", "T", 2000, "movie", str(pdir), cfg))
    assert res["ok"] and res["errors"] == []   # never imported, so no load errors on the sources screen


def test_safe_filename_rules():
    assert runner._safe_filename("_helper.py") == "_helper.py"
    assert runner._safe_filename("../../x.py") == "x.py"        # directories are stripped, never followed
    for bad in ("x.txt", "a..b.py", ".hidden.py", ""):
        with pytest.raises(ValueError):
            runner._safe_filename(bad)


def test_plugins_can_import_helper_library_and_see_updates(tmp_path):
    pdir = tmp_path / "providers"
    cfg = str(tmp_path / "providers_config.json")
    plugin = ("import cineresolvers\n"
              "def search(tmdb_id, imdb_id, title, original_title, year, media_type):\n"
              "    return [{'title': 'x', 'url': 'https://e/' + cineresolvers.VALUE}]\n")
    def run():
        res = json.loads(runner.find_streams(1, None, "T", "T", 2000, "movie", str(pdir), cfg))
        assert res["ok"] and res["errors"] == [], res
        return [s["url"] for s in res["streams"]]

    runner.install_provider_from_text("cineresolvers.py", "VALUE = 'v1'\n", str(pdir))
    runner.install_provider_from_text("plug.py", plugin, str(pdir))
    assert run() == ["https://e/v1"]
    run()
    assert sys.path.count(os.path.abspath(str(pdir))) == 1      # no duplicates
    runner.install_provider_from_text("cineresolvers.py", "VALUE = 'v2'\n", str(pdir))
    assert run() == ["https://e/v2"]                             # updated library is re-imported


def test_normalize_passes_subtitles_and_stays_compatible():
    base = {"title": "t", "url": "https://e/v.m3u8"}
    assert runner._normalize(base, "p")["subtitles"] == []                      # old providers: no field
    assert runner._normalize(dict(base, subtitles=None), "p")["subtitles"] == []
    assert runner._normalize(dict(base, subtitles="oops"), "p")["subtitles"] == []

    subs = [{"url": "https://e/pl.vtt", "lang": "pl", "label": "Polski"},
            {"url": "https://e/en.vtt", "lang": "en"},                         # label defaults to lang
            {"url": "", "lang": "pl"}, {"lang": "pl"}, "junk", None,            # invalid entries are dropped
            {"url": "ftp://e/x.vtt", "lang": "pl"}]
    out = runner._normalize(dict(base, subtitles=subs), "p")
    assert out["subtitles"] == [{"url": "https://e/pl.vtt", "lang": "pl", "label": "Polski"},
                                {"url": "https://e/en.vtt", "lang": "en", "label": "en"}]
    assert out["url"] == base["url"] and out["provider_id"] == "p"


def test_runtime_credentials_are_in_memory_only_and_override_the_file(tmp_path):
    """The TorBox key comes from the app's encrypted store at run time: exposed to the module, never written to disk."""
    import types
    creds = tmp_path / "provider_credentials.json"
    creds.write_text(json.dumps({"torbox_provider": {"login": "old", "password": "from-file"}}))
    try:
        assert json.loads(runner.set_runtime_credentials("torbox_provider", "torbox", "SECRET-KEY"))["ok"]
        mod = types.SimpleNamespace()
        runner._expose_credentials(mod, str(creds), "ext:torbox_provider")
        assert mod.CREDENTIALS == {"login": "torbox", "password": "SECRET-KEY"}
        other = types.SimpleNamespace()
        runner._expose_credentials(other, str(creds), "ext:filman_provider")
        assert other.CREDENTIALS == {}
        assert "SECRET-KEY" not in creds.read_text()
        runner.set_runtime_credentials("torbox_provider", "torbox", "")  # empty = forget
        runner._expose_credentials(mod, str(creds), "ext:torbox_provider")
        assert mod.CREDENTIALS["password"] == "from-file"
    finally:
        runner._RUNTIME_CREDENTIALS.clear()


_KEY = "28622fAAAA-bbbb-cccc-dddd-eeeeeeeeeeee"


@pytest.mark.parametrize("text", [
    "https://nexus.tb-cdn.st/dld/abc?token=" + _KEY,
    "x?a=1&api_key=" + _KEY + "&b=2",
    "x?access_token=" + _KEY,
    "Authorization: Bearer " + _KEY,
    "bearer " + _KEY,
    '{"key": "' + _KEY + '"}',
    "HTTPSConnectionPool(host='h', port=443): Max retries exceeded with url: /v1/requestdl?token=" + _KEY + "&id=1 (Caused by X)",
])
def test_mask_secrets_removes_keys(text):
    out = runner._mask_secrets(text)
    assert "28622f" not in out and "eeeeeeeeeeee" not in out
    assert "***" in out


def test_mask_secrets_leaves_harmless_text_alone():
    s = "find_streams ok; monkey=banana; tokens=3; https://example.com/a?id=7&page=2"
    assert runner._mask_secrets(s) == s


def test_masked_stream_masks_plugin_prints_and_log(capsys):
    import io
    buf = io.StringIO()
    w = runner._MaskedStream(buf)
    assert w.write("resolved https://h/x?token=" + _KEY + "\n") > 0
    assert _KEY not in buf.getvalue() and "token=***" in buf.getvalue()
    runner._log("provider failed: https://h/x?token=" + _KEY)  # off-device: goes to stderr
    err = capsys.readouterr().err
    assert _KEY not in err and "28622f" not in err


def test_runtime_credentials_carry_tmdb_key_only_when_given(tmp_path):
    import types
    try:
        runner.set_runtime_credentials("tb7_provider", "u", "p", "TMDB-TEST-KEY")
        mod = types.SimpleNamespace()
        runner._expose_credentials(mod, None, "ext:tb7_provider")
        assert mod.CREDENTIALS == {"login": "u", "password": "p", "tmdb_key": "TMDB-TEST-KEY"}
        runner.set_runtime_credentials("tb7_provider", "u", "p")
        runner._expose_credentials(mod, None, "ext:tb7_provider")
        assert "tmdb_key" not in mod.CREDENTIALS
    finally:
        runner._RUNTIME_CREDENTIALS.clear()


def _tb7_dir(tmp_path, body):
    d = tmp_path / "providers"
    d.mkdir()
    (d / "tb7_provider.py").write_text(body)
    return str(d)


def test_check_login_makes_exactly_one_attempt_and_reports_result(tmp_path):
    calls = tmp_path / "calls.txt"
    body = ("CREDENTIALS = {}\n"
            "def _login():\n"
            "    open(%r, 'a').write('x')\n"
            "    if CREDENTIALS.get('password') != 'good':\n"
            "        raise ValueError('nope')\n"
            "    return 1\n" % str(calls))
    d = _tb7_dir(tmp_path, body)
    try:
        runner.set_runtime_credentials("tb7_provider", "u", "bad")
        res = json.loads(runner.check_login("ext:tb7_provider", d))
        assert res == {"ok": True, "result": "rejected"}
        assert calls.read_text() == "x"            # one attempt, no retry
        runner.set_runtime_credentials("tb7_provider", "u", "good")
        assert json.loads(runner.check_login("ext:tb7_provider", d))["result"] == "ok"
    finally:
        runner._RUNTIME_CREDENTIALS.clear()


def test_check_login_network_error_is_unavailable_and_message_not_returned(tmp_path):
    body = "CREDENTIALS = {}\ndef _login():\n    raise OSError('boom SECRET-PW')\n"
    d = _tb7_dir(tmp_path, body)
    try:
        runner.set_runtime_credentials("tb7_provider", "u", "SECRET-PW")
        out = runner.check_login("ext:tb7_provider", d)
        assert json.loads(out)["result"] == "unavailable"
        assert "SECRET-PW" not in out
    finally:
        runner._RUNTIME_CREDENTIALS.clear()


def test_check_login_missing_plugin_is_not_ok(tmp_path):
    out = json.loads(runner.check_login("ext:tb7_provider", str(tmp_path)))
    assert out["ok"] is False


def test_tb7_links_are_masked_in_logs():
    t = runner._mask_secrets("GET https://tb7.pl/mojekonto/sciagaj/AbC123SECRET/film.mkv?download_token=TOK123 end")
    assert "AbC123SECRET" not in t and "TOK123" not in t
    assert runner._mask_secrets("https://tb7.pl/mojekonto/szukaj") == "https://tb7.pl/mojekonto/szukaj"


def test_normalize_passes_size_and_owned_only_when_given():
    base = {"url": "https://h/x", "title": "t"}
    a = runner._normalize(dict(base, size=" 9,74 GB ", owned=False), "p", "ext:p")
    assert a["size"] == "9,74 GB" and a["owned"] is False
    b = runner._normalize(dict(base), "p", "ext:p")
    assert b["size"] == "" and "owned" not in b
    assert "owned" not in runner._normalize(dict(base, owned="no"), "p", "ext:p")  # only a real bool counts


def _plugin_dir(tmp_path, body):
    d = tmp_path / "providers"
    d.mkdir()
    (d / "x_provider.py").write_text(body)
    return str(d)


@pytest.mark.parametrize("ret,expected", [("12.5", 12.5), ("12,5", 12.5), (7, 7.0), ("{'remaining_gb': 3}", None), (None, None), ("abc", None), (-1, None)])
def test_transfer_info_values(tmp_path, ret, expected):
    d = _plugin_dir(tmp_path, "def transfer_info():\n    return %r\n" % (ret,))
    out = json.loads(runner.transfer_info("ext:x_provider", d, 5))
    assert out == {"ok": True, "remaining_gb": expected}


def test_transfer_info_dict_answer(tmp_path):
    d = _plugin_dir(tmp_path, "def transfer_info():\n    return {'remaining_gb': 4.25}\n")
    assert json.loads(runner.transfer_info("ext:x_provider", d, 5))["remaining_gb"] == 4.25


def test_transfer_info_missing_error_and_timeout_mean_no_data(tmp_path):
    assert json.loads(runner.transfer_info("ext:x_provider", _plugin_dir(tmp_path / "a", "X = 1\n") if (tmp_path / "a").mkdir() is None else "", 5))["remaining_gb"] is None
    d2 = _plugin_dir(tmp_path / "b", "def transfer_info():\n    raise RuntimeError('boom')\n") if (tmp_path / "b").mkdir() is None else ""
    assert json.loads(runner.transfer_info("ext:x_provider", d2, 5)) == {"ok": True, "remaining_gb": None}
    d3 = _plugin_dir(tmp_path / "c", "import time\ndef transfer_info():\n    time.sleep(1.5)\n    return 9\n") if (tmp_path / "c").mkdir() is None else ""
    assert json.loads(runner.transfer_info("ext:x_provider", d3, 0.2))["remaining_gb"] is None


def test_resolve_stream_passes_exactly_the_chosen_source_to_the_plugin(tmp_path):
    """Two sources of one title (same name, other host): each resolve gets its own resolve_data, nothing from the other one."""
    body = ("def resolve(source):\n"
            "    rd = source['resolve_data']\n"
            "    return {'url': 'https://cdn/' + rd['host'] + '/' + rd['link'], 'host': rd['host']}\n")
    d = _tb7_dir(tmp_path, body)
    def src(host, link):
        return json.dumps({"title": "Film", "url": link, "needs_resolve": True, "host": host, "provider": "tb7",
                           "resolve_data": {"host": host, "link": link}})
    first = json.loads(runner.resolve_stream("ext:tb7_provider", src("Rapidgator", "l1"), d, 5))
    second = json.loads(runner.resolve_stream("ext:tb7_provider", src("Nitroflare", "l2"), d, 5))
    assert first["source"]["url"] == "https://cdn/Rapidgator/l1"
    assert second["source"]["url"] == "https://cdn/Nitroflare/l2"
    assert second["source"]["needs_resolve"] is False


def test_normalize_passes_only_listed_extra_fields():
    base = {"title": "t", "url": "https://example.test/v", "provider": "p"}
    out = runner._normalize(dict(base, multi_audio=True, stream_type=" HLS "), "p", "ext:p")
    assert out["multi_audio"] is True
    assert out["stream_type"] == "hls"
    assert runner._normalize(dict(base, stream_type="dash"), "p")["stream_type"] == "dash"
    assert runner._normalize(dict(base, stream_type="progressive"), "p")["stream_type"] == "progressive"
    # wrong types / values are dropped, old providers keep the old shape
    for bad in ({"multi_audio": "yes"}, {"multi_audio": 1}, {"stream_type": "rtmp"}, {"stream_type": ["hls"]},
                {"stream_type": "x" * 500}):
        o = runner._normalize(dict(base, **bad), "p")
        assert "multi_audio" not in o and "stream_type" not in o
    plain = runner._normalize(base, "p")
    assert "multi_audio" not in plain and "stream_type" not in plain


def test_normalize_reserved_fields_cannot_be_overridden():
    base = {"title": "t", "url": "https://example.test/v", "provider": "p",
            "provider_id": "ext:evil", "needs_resolve": "no", "secret_blob": {"a": 1}, "episode_aware": False}
    out = runner._normalize(base, "p", "ext:p")
    assert out["provider_id"] == "ext:p"
    assert out["needs_resolve"] is True  # bool() of the given value, as before
    assert "secret_blob" not in out and "episode_aware" not in out


def test_original_language_only_for_providers_with_the_parameter(tmp_path):
    def old(tmdb_id, imdb_id, title, original_title, year, media_type):
        pass

    def kw(tmdb_id, imdb_id, title, original_title, year, media_type, **kwargs):
        pass

    def new(tmdb_id, imdb_id, title, original_title, year, media_type, season=None, episode=None, original_language=None):
        pass

    assert runner._language_kwargs(old, "pl") == {}
    assert runner._language_kwargs(kw, "pl") == {}          # only a named parameter, no **kwargs guessing
    assert runner._language_kwargs(new, "pl") == {"original_language": "pl"}
    assert runner._language_kwargs(new, None) == {}

    pdir = tmp_path / "providers"
    cfg = str(tmp_path / "providers_config.json")
    runner.install_provider_from_text("oldp.py", (
        "def search(tmdb_id, imdb_id, title, original_title, year, media_type):\n"
        "    return [{'title': 'old', 'url': 'https://e/old'}]\n"), str(pdir))
    runner.install_provider_from_text("newp.py", (
        "def search(tmdb_id, imdb_id, title, original_title, year, media_type, season=None, episode=None,"
        " original_language=None):\n"
        "    return [{'title': 'new', 'url': 'https://e/' + str(original_language)}]\n"), str(pdir))
    res = json.loads(runner.find_streams(1, None, "T", "T", 2000, "movie", str(pdir), cfg, None, None, None, "pl"))
    assert res["ok"] and res["errors"] == [], res
    assert sorted(s["url"] for s in res["streams"]) == ["https://e/old", "https://e/pl"]
    # without the language (older app call): the new provider gets its default
    res = json.loads(runner.find_streams(1, None, "T", "T", 2000, "movie", str(pdir), cfg))
    assert sorted(s["url"] for s in res["streams"]) == ["https://e/None", "https://e/old"]


# --- hosts switched off in cineresolvers (DISABLED_HOSTS / host_disabled) ---

_HOSTS_PLUGIN = (
    "def search(tmdb_id, imdb_id, title, original_title, year, media_type):\n"
    "    return [{'title': 'p · vidneo', 'url': 'https://e.example/1', 'host': 'Vidneo'},\n"
    "            {'title': 'p · x', 'url': 'https://cdn.VIDNEO.cc/e/2', 'host': 'x'},\n"
    "            {'title': 'p · voe', 'url': 'https://voe.sx/e/3', 'host': 'voe.sx'}]\n")


def _hosts_lib(hosts):
    return ("DISABLED_HOSTS = %r\n"
            "def host_disabled(source):\n"
            "    names = {h.lower() for h in DISABLED_HOSTS}\n"
            "    blob = ' '.join(str(source.get(k) or '') for k in ('host', 'title', 'url')).lower()\n"
            "    return any(n in blob for n in names)\n" % (set(hosts),))


def _hosts_run(tmp_path, lib=None):
    pdir = tmp_path / "providers"
    runner.install_provider_from_text("hp_provider.py", _HOSTS_PLUGIN, str(pdir))
    if lib is not None:
        runner.install_provider_from_text("cineresolvers.py", lib, str(pdir))
    res = json.loads(runner.find_streams(1, "", "T", "T", 2020, "movie", str(pdir)))
    assert res["ok"]
    return sorted(s["url"] for s in res["streams"])


def test_disabled_host_sources_are_dropped_others_stay(tmp_path):
    assert _hosts_run(tmp_path, _hosts_lib({"vidneo"})) == ["https://voe.sx/e/3"]


def test_empty_disabled_list_drops_nothing(tmp_path):
    assert len(_hosts_run(tmp_path, _hosts_lib(set()))) == 3


def test_no_library_drops_nothing(tmp_path):
    assert len(_hosts_run(tmp_path)) == 3


def test_old_library_without_host_disabled_drops_nothing(tmp_path):
    assert len(_hosts_run(tmp_path, "VALUE = 1\n")) == 3


def test_failing_host_check_keeps_the_source(tmp_path):
    assert len(_hosts_run(tmp_path, "def host_disabled(source):\n    raise RuntimeError('x')\n")) == 3


# --- "wymaga zalogowania" only for providers with login + password fields ---

def test_login_note_only_for_login_fields(tmp_path):
    pdir = tmp_path / "providers"
    login = ("CREDENTIALS = {}\n"
             "def search(tmdb_id, imdb_id, title, original_title, year, media_type):\n"
             "    e = CREDENTIALS or {}\n"
             "    return [] if not (e.get('login') and e.get('password')) else []\n")
    settings_only = ("CREDENTIALS = {}\n"
                     "def search(tmdb_id, imdb_id, title, original_title, year, media_type):\n"
                     "    d = (CREDENTIALS or {}).get('domain') or 'a.example'\n"
                     "    return []\n")
    runner.install_provider_from_text("withlogin_provider.py", login, str(pdir))
    runner.install_provider_from_text("domainonly_provider.py", settings_only, str(pdir))
    runner.install_provider_from_text("plain_provider.py", GOOD, str(pdir))
    items = {p["filename"]: p for p in json.loads(runner.list_providers(str(pdir)))["providers"]}
    assert items["withlogin_provider.py"]["requires_config"] and items["withlogin_provider.py"]["requires_login"]
    assert items["domainonly_provider.py"]["requires_config"] and not items["domainonly_provider.py"]["requires_login"]
    assert not items["plain_provider.py"]["requires_config"] and not items["plain_provider.py"]["requires_login"]
