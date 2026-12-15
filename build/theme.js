/*
 * AMOLED dark theme engine for the Amazon Android app (WebView/MASH layer).
 * Injected by com.amazon.theme.AmoledTheme on every page finish.
 *
 * Each element gets exactly ONE background decision, and its text colour is
 * derived from that decision. That ordering matters: an earlier version
 * accent-coloured a tile and then flattened its gradient to black, which left
 * black labels on a black surface (invisible text).
 *
 * Placeholders __ACCENT__ and __HUE__ are substituted at runtime.
 */
(function () {
  try {
    var A = '__ACCENT__';
    var H = __HUE__;
    var U = (typeof __URL__ === 'string') ? __URL__ : '';

    // In-app theme entry points. The chooser itself is native; these just call it.
    function openTheme() {
      try {
        if (window.AmoledBridge) { window.AmoledBridge.openTheme(); return; }
        window.location.href = 'amoled://theme';
      } catch (e) {}
    }

    // Our own nodes are already styled; keep the recolour pass away from them.
    function markTree(root) {
      root.__amoledDone = 1;
      var kids = root.querySelectorAll('*');
      for (var j = 0; j < kids.length; j++) kids[j].__amoledDone = 1;
    }

    /**
     * Amazon's Settings screen is server-rendered MASH HTML, so it can never
     * gain a Theme row upstream. Add one on the client and wire it to the
     * native chooser through AmoledBridge.
     */
    function injectSettingsRow() {
      if (document.getElementById('amoled-settings-row')) return;
      var urlHit = /settings/i.test(U);
      var titleHit = /settings/i.test(document.title || '');
      var textHit = false;
      if (document.body) {
        var txt = document.body.innerText || '';
        textHit = /settings/i.test(txt) && /language|notification|account|region|country/i.test(txt);
      }
      if (!urlHit && !titleHit && !textHit) return;

      var host = null;
      var withId = document.querySelectorAll('[id]');
      for (var i = 0; i < withId.length; i++) {
        if (/setting/i.test(withId[i].id) && withId[i].children.length > 1) {
          host = withId[i];
          break;
        }
      }
      if (!host) {
        host = document.getElementById('a-page') || document.querySelector('main')
            || document.querySelector('.a-page') || document.body;
      }
      if (!host) return;

      var row = document.createElement('div');
      row.id = 'amoled-settings-row';
      row.setAttribute('style',
        'display:flex;align-items:center;gap:14px;padding:16px 14px;margin:6px 0 12px;'
        + 'background:#101010!important;color:#EDEDED!important;border:1px solid #262626;'
        + 'border-radius:10px;cursor:pointer;');
      row.innerHTML =
          '<span style="width:22px;height:22px;border-radius:50%;background:' + A
        + '!important;border:2px solid #333;flex:none;"></span>'
        + '<span style="flex:1;text-align:left;">'
        + '<span style="display:block;font:600 15px/1.3 sans-serif;color:#EDEDED!important;">Theme</span>'
        + '<span style="display:block;margin-top:3px;font:400 12px/1.3 sans-serif;'
        + 'color:#9AA0A6!important;">AMOLED - ' + (window.AmoledBridge
        && AmoledBridge.accentName ? AmoledBridge.accentName() : 'change accent') + '</span>'
        + '</span>'
        + '<span style="font:400 22px/1 sans-serif;color:#6E7378!important;">&#8250;</span>';
      row.onclick = openTheme;
      host.insertBefore(row, host.firstChild);
      markTree(row);
    }

    function parse(s) {
      if (!s) return null;
      var m = s.match(/rgba?\(([^)]+)\)/);
      if (!m) return null;
      var p = m[1].split(',').map(function (x) { return parseFloat(x); });
      return { r: p[0], g: p[1], b: p[2], a: (p.length > 3 ? p[3] : 1) };
    }
    function lum(c) { return (0.2126 * c.r + 0.7152 * c.g + 0.0722 * c.b) / 255; }
    function sat(c) {
      var mx = Math.max(c.r, c.g, c.b), mn = Math.min(c.r, c.g, c.b);
      return mx === 0 ? 0 : (mx - mn) / mx;
    }
    function hue(c) {
      var mx = Math.max(c.r, c.g, c.b), mn = Math.min(c.r, c.g, c.b), d = mx - mn;
      if (d === 0) return 0;
      var h;
      if (mx === c.r) h = ((c.g - c.b) / d) % 6;
      else if (mx === c.g) h = (c.b - c.r) / d + 2;
      else h = (c.r - c.g) / d + 4;
      h *= 60;
      return h < 0 ? h + 360 : h;
    }
    function isAmber(c) { return sat(c) > 0.45 && hue(c) > 15 && hue(c) < 58; }

    var SKIP = { VIDEO: 1, CANVAS: 1, SVG: 1, PATH: 1, SCRIPT: 1, STYLE: 1, IFRAME: 1 };

    function process(root) {
      var els = root.querySelectorAll('*');
      for (var i = 0; i < els.length; i++) {
        var el = els[i];
        if (el.__amoledDone) continue;
        el.__amoledDone = 1;

        var tag = el.tagName;
        if (SKIP[tag]) continue;

        if (tag === 'IMG' || tag === 'PICTURE') {
          // Photos keep their pixels; drop white mats behind transparent PNGs.
          el.style.setProperty('background-color', 'transparent', 'important');
          // Amazon blends thumbnails with `mix-blend-mode: multiply` so their
          // white background merges into the (formerly white) card. Against a
          // black card that renders the whole image black, so restore normal
          // compositing.
          el.style.setProperty('mix-blend-mode', 'normal', 'important');
          continue;
        }

        var cs;
        try { cs = getComputedStyle(el); } catch (e) { continue; }

        // ---------- background: decide once ----------
        var kind = 'none';      // none | black | accent | photo
        var bgi = cs.backgroundImage || 'none';
        var hasPhoto = bgi !== 'none' && bgi.indexOf('url(') >= 0;
        var hasGradient = bgi !== 'none' && bgi.indexOf('gradient') >= 0;
        var bg = parse(cs.backgroundColor);

        if (hasPhoto) {
          // Product photos / textures: never repaint, or the image is lost.
          kind = 'photo';
        } else if (hasGradient) {
          if (!el.querySelector('img')) {
            el.style.setProperty('background-image', 'none', 'important');
            el.style.setProperty('background-color', '#000000', 'important');
            kind = 'black';
          } else {
            kind = 'photo';
          }
        } else if (bg && bg.a > 0.04) {
          var l = lum(bg);
          if (l > 0.32) {
            if (isAmber(bg)) {
              el.style.setProperty('background-color', A, 'important');
              el.__amoledAccent = 1;   // remember for instant re-accent
              kind = 'accent';
            } else {
              el.style.setProperty('background-color',
                l > 0.70 ? '#000000' : (l > 0.42 ? '#0A0A0A' : '#101010'), 'important');
              kind = 'black';
            }
          }
        }

        // ---------- foreground: derive from the decision above ----------
        var fg = parse(cs.color);
        if (kind === 'accent') {
          el.style.setProperty('color', '#000000', 'important');
          var kids = el.querySelectorAll('*');
          if (kids.length <= 40) {
            for (var k = 0; k < kids.length; k++) {
              var kb = parse(getComputedStyle(kids[k]).backgroundColor);
              if (!kb || kb.a < 0.05) {
                kids[k].style.setProperty('color', '#000000', 'important');
              }
            }
          }
        } else if (fg && kind !== 'photo') {
          var fl = lum(fg), fs = sat(fg), fh = hue(fg);
          if (fs > 0.35 && fh > 150 && fh < 265 && fl < 0.75) {
            el.style.setProperty('color', A, 'important');          // links
            el.__amoledLink = 1;
          } else if ((fh > 330 || fh < 12) && fs > 0.4 && fl < 0.55) {
            el.style.setProperty('color', '#FF6B6B', 'important');  // deal reds
          } else if (fs <= 0.35 && fl < 0.42) {
            el.style.setProperty('color', fl < 0.14 ? '#EDEDED' : '#C7CBCF', 'important');
          }
        }

        var bt = parse(cs.borderTopColor);
        if (bt && bt.a > 0.1 && lum(bt) > 0.5) {
          el.style.setProperty('border-color', '#232323', 'important');
        }
        if (cs.boxShadow && cs.boxShadow !== 'none' && kind !== 'photo') {
          el.style.setProperty('box-shadow', 'none', 'important');
        }
        // Any multiply blend against a black surface erases the content.
        if (cs.mixBlendMode && cs.mixBlendMode !== 'normal') {
          el.style.setProperty('mix-blend-mode', 'normal', 'important');
        }
      }
    }

    var de = document.documentElement;
    de.style.setProperty('color-scheme', 'dark', 'important');
    de.style.setProperty('background-color', '#000000', 'important');
    if (document.body) {
      document.body.style.setProperty('background-color', '#000000', 'important');
      document.body.style.setProperty('color', '#EDEDED', 'important');
    }
    process(document);
    injectSettingsRow();

    if (window.__amoledObs) window.__amoledObs.disconnect();
    var pending = null;
    window.__amoledObs = new MutationObserver(function () {
      if (pending) return;
      pending = setTimeout(function () {
        pending = null;
        process(document);
        injectSettingsRow();
      }, 350);
    });
    window.__amoledObs.observe(de, { childList: true, subtree: true });

    de.setAttribute('data-amoled', 'v2:' + H + ':' + A);

    /**
     * Called by AmoledTheme.refresh() the moment the user picks a new accent.
     * Repaints only accent-derived colours in place; no reload, no app restart.
     */
    window.__amoledUpdate = function (next, hue) {
      A = next;
      H = hue;
      var all = document.querySelectorAll('*');
      for (var i = 0; i < all.length; i++) {
        var el = all[i];
        if (el.__amoledAccent) {
          el.style.setProperty('background-color', A, 'important');
        }
        if (el.__amoledLink) {
          el.style.setProperty('color', A, 'important');
        }
      }
      var row = document.getElementById('amoled-settings-row');
      if (row && row.firstElementChild) {
        row.firstElementChild.style.setProperty('background-color', A, 'important');
      }
      de.setAttribute('data-amoled', 'v2:' + H + ':' + A);
      return 'updated ' + A;
    };

    return 'ok nodes=' + document.querySelectorAll('*').length;
  } catch (e) {
    return 'ERR:' + e;
  }
})();
