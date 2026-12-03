"""Minimal xbmcaddon shim."""

_settings = {}


class Addon(object):
    def __init__(self, id="plugin.video.poc"):
        self._id = id
        self._info = {
            "id": id, "name": id, "version": "0.0.1", "author": "poc",
            "path": "", "profile": "special://profile/addon_data/" + id,
        }

    def getSetting(self, key):
        return _settings.get((self._id, key), "")

    def setSetting(self, key, value):
        _settings[(self._id, key)] = str(value)

    def getSettingBool(self, key):
        return self.getSetting(key).lower() == "true"

    def getSettingInt(self, key):
        try:
            return int(self.getSetting(key))
        except ValueError:
            return 0

    def getAddonInfo(self, key):
        return self._info.get(key, "")

    def getLocalizedString(self, id):
        return ""
