"""Base contract for stream providers (scrapers).

A provider module (built-in in providers/ or external in <filesDir>/providers/) must expose
either a class `Provider(BaseProvider)` or a module-level function
`search(tmdb_id, imdb_id, title, original_title, year, media_type) -> list[dict]`.

Every returned dict is a StreamSource:
    title, url, quality (1080p/720p/4K...), language (PL Lektor/PL Napisy/ENG...),
    host, provider, headers (dict)
Series (media_type "tv"): a provider whose search() also declares optional parameters `season` and/or `episode`
(e.g. `def search(self, tmdb_id, imdb_id, title, original_title, year, media_type, season=None, episode=None)`)
receives them; providers with the plain 6-argument signature keep working and their sources are flagged
`episode_aware: false` by the runner.
Optional two-step fields (default: single-step, backward compatible):
    needs_resolve (bool, default False) - url is only a placeholder/intermediate, call resolve() on click
    resolve_data (dict, default {})      - provider-specific payload for the second step (item id, intermediate URL...)

Login/password: the runner sets the module attribute `CREDENTIALS` to this provider's own entry
({"login": ..., "password": ...}, or {} when nothing is saved) before search()/resolve() run.

Second step: `BaseProvider.resolve(source) -> dict` (or a module-level `resolve(source)`), returning the
final source dict (real `url`, optionally updated `headers`/`quality`/`language`...). Default: returns source unchanged.
"""


def make_source(title, url, quality="", language="", host="", provider="", headers=None,
                needs_resolve=False, resolve_data=None, subtitles=None):
    return {
        "title": title,
        "url": url,
        "quality": quality,
        "language": language,
        "host": host,
        "provider": provider,
        "headers": dict(headers or {}),
        "needs_resolve": bool(needs_resolve),
        "resolve_data": dict(resolve_data or {}),
        "subtitles": list(subtitles or []),   # optional: [{"url": ".vtt", "lang": "pl", "label": "Polski"}]
    }


class BaseProvider(object):
    NAME = "base"

    def search(self, tmdb_id, imdb_id, title, original_title, year, media_type):
        raise NotImplementedError

    def resolve(self, source):
        """Second step for sources with needs_resolve=True. Default: source unchanged."""
        return source
