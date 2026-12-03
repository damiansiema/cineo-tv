"""Minimal xbmc shim."""
LOGDEBUG = 0
LOGINFO = 1
LOGWARNING = 2
LOGERROR = 3
LOGFATAL = 4

_LEVELS = {0: "DEBUG", 1: "INFO", 2: "WARNING", 3: "ERROR", 4: "FATAL"}
log_buffer = []


def log(msg, level=LOGDEBUG):
    line = "[xbmc][%s] %s" % (_LEVELS.get(level, level), msg)
    log_buffer.append(line)
    print(line)


def getInfoLabel(name):
    return ""


def executebuiltin(cmd, wait=False):
    log("executebuiltin: %s" % cmd)


def sleep(ms):
    import time
    time.sleep(ms / 1000.0)


class Monitor(object):
    def abortRequested(self):
        return False

    def waitForAbort(self, timeout=0):
        return False


class Keyboard(object):
    def __init__(self, *a, **k):
        pass
