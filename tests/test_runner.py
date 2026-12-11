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
