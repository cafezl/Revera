package app.myspoti.host.android

internal object EmeAudioSync {
    const val SCRIPT: String = """
              const pendingKeys = new Set();
              const keyWaiters = [];
              const origPause = HTMLMediaElement.prototype.pause;
              const releaseKeys = () => {
                if (pendingKeys.size > 0) return;
                while (keyWaiters.length) keyWaiters.shift()();
                media.forEach(el => {
                  if (el.__mspKeyHold && !el.__mspUserPaused) {
                    el.__mspKeyHold = false;
                    Promise.resolve(play.call(el)).catch(() => {});
                  }
                });
              };
              const markKeyDone = s => {
                if (pendingKeys.delete(s)) {
                  if (s.__mspTimer) { clearTimeout(s.__mspTimer); s.__mspTimer = 0; }
                  releaseKeys();
                }
              };
              HTMLMediaElement.prototype.pause = function () {
                this.__mspKeyHold = false;
                this.__mspUserPaused = true;
                return origPause.apply(this, arguments);
              };
              if (typeof MediaKeySession !== 'undefined') {
                const origGen = MediaKeySession.prototype.generateRequest;
                const origUpd = MediaKeySession.prototype.update;
                const origCls = MediaKeySession.prototype.close;
                MediaKeySession.prototype.generateRequest = function () {
                  pendingKeys.add(this);
                  if (this.__mspTimer) clearTimeout(this.__mspTimer);
                  this.__mspTimer = setTimeout(() => markKeyDone(this), 4000);
                  media.forEach(el => {
                    if (!el.paused && el.mediaKeys && el.currentTime < 1.5 && !el.__mspUserPaused) {
                      el.__mspKeyHold = true;
                      origPause.call(el);
                    }
                  });
                  const p = origGen.apply(this, arguments);
                  if (p && typeof p.catch === 'function') p.catch(() => markKeyDone(this));
                  return p;
                };
                MediaKeySession.prototype.update = function () {
                  const p = origUpd.apply(this, arguments);
                  if (p && typeof p.finally === 'function') p.finally(() => markKeyDone(this));
                  else markKeyDone(this);
                  return p;
                };
                MediaKeySession.prototype.close = function () {
                  markKeyDone(this);
                  return origCls.apply(this, arguments);
                };
              }
              HTMLMediaElement.prototype.play = function () {
                media.add(this);
                silence(this);
                this.__mspUserPaused = false;
                if (window.__mspQuiet) { this.muted = false; this.volume = 0.001; }
                if (pendingKeys.size > 0 && this.mediaKeys && this.currentTime < 1.5) {
                  this.__mspKeyHold = true;
                  const self = this;
                  const args = arguments;
                  return new Promise((resolve, reject) => {
                    keyWaiters.push(() => {
                      if (self.__mspUserPaused) { self.__mspKeyHold = false; resolve(); return; }
                      self.__mspKeyHold = false;
                      Promise.resolve(play.apply(self, args)).then(resolve, reject);
                    });
                  });
                }
                return play.apply(this, arguments);
              };
"""
}
