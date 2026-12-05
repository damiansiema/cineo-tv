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
    assert not json.loads(runner.install_provider_from_text("_hidden.py", GOOD, str(tmp_path)))["ok"]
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
