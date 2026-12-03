"""Minimal xbmcvfs shim mapped to the app's files/cache dirs."""
import os


def _base():
    try:
        from com.chaquo.python import Python
        ctx = Python.getPlatform().getApplication()
        return str(ctx.getFilesDir().getAbsolutePath()), str(ctx.getCacheDir().getAbsolutePath())
    except Exception:
        return "/tmp/kodi_files", "/tmp/kodi_cache"


def translatePath(path):
    files, cache = _base()
    mapping = {
        "special://home": files,
        "special://profile": os.path.join(files, "profile"),
        "special://userdata": os.path.join(files, "userdata"),
        "special://temp": cache,
        "special://masterprofile": os.path.join(files, "userdata"),
    }
    for prefix, target in mapping.items():
        if path.startswith(prefix):
            return os.path.join(target, path[len(prefix):].lstrip("/"))
    return path


def exists(path):
    return os.path.exists(path)


def mkdir(path):
    try:
        os.mkdir(path)
        return True
    except OSError:
        return False


def mkdirs(path):
    try:
        os.makedirs(path, exist_ok=True)
        return True
    except OSError:
        return False


def delete(path):
    try:
        os.remove(path)
        return True
    except OSError:
        return False


def listdir(path):
    dirs, files = [], []
    for n in os.listdir(path):
        (dirs if os.path.isdir(os.path.join(path, n)) else files).append(n)
    return dirs, files


class File(object):
    def __init__(self, path, mode="r"):
        self._f = open(path, mode)

    def read(self, size=-1):
        return self._f.read(size)

    def write(self, data):
        return self._f.write(data)

    def close(self):
        self._f.close()
