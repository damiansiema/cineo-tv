"""Minimal xbmcgui mocks to prevent import errors."""


class Dialog(object):
    def ok(self, heading, message="", *a):
        return True

    def yesno(self, heading, message="", *a, **k):
        return True

    def notification(self, heading, message="", *a, **k):
        return True

    def select(self, heading, items, *a, **k):
        return -1

    def input(self, heading, *a, **k):
        return ""


class DialogProgress(object):
    def create(self, *a, **k): pass
    def update(self, *a, **k): pass
    def iscanceled(self): return False
    def close(self): pass


class ListItem(object):
    def __init__(self, label="", label2="", path=""):
        self._label, self._label2, self._path = label, label2, path
        self._props, self._info = {}, {}

    def getLabel(self): return self._label
    def setLabel(self, v): self._label = v
    def getPath(self): return self._path
    def setPath(self, v): self._path = v
    def setProperty(self, k, v): self._props[k] = v
    def getProperty(self, k): return self._props.get(k, "")
    def setInfo(self, type, info): self._info.update(info)
    def setArt(self, d): pass
    def addStreamInfo(self, *a): pass
