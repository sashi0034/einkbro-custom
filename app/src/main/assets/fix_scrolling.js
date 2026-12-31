(function() {
    function findScrollableParent(element) {
        if (!element || element === document.body || element === document.documentElement) {
            return null;
        }

        if (element.scrollHeight > element.clientHeight + 1) {
            var overflowY = window.getComputedStyle(element).overflowY;
            if (overflowY === 'auto' || overflowY === 'scroll') {
                return element;
            }
        }

        return findScrollableParent(element.parentElement);
    }

    function viewport() {
        var v = window.visualViewport;
        return v || {offsetTop: 0, offsetLeft: 0, width: window.innerWidth, height: window.innerHeight};
    }

    function findInnerScrollable() {
        var v = viewport();
        var centerX = v.offsetLeft + v.width / 2;
        var centerY = v.offsetTop + v.height / 2;
        var element = document.elementFromPoint(centerX, centerY);
        var fromCenter = findScrollableParent(element);
        if (fromCenter) return fromCenter;

        var fromActive = findScrollableParent(document.activeElement);
        if (fromActive) return fromActive;

        return null;
    }

    // Capture-phase scroll listener: catches ALL inner element scrolls,
    // including finger swipes, so pull-to-refresh is correctly blocked.
    document.addEventListener('scroll', function(e) {
        var target = e.target;
        if (target && target !== document && target !== document.documentElement
            && target !== document.body && typeof androidApp !== 'undefined') {
            androidApp.onInnerScrollChanged(
                target.scrollTop <= 0,
                target.scrollTop,
                target.scrollHeight,
                target.clientHeight
            );
        }
    }, true);

    // Hit-test on touchstart: if the finger landed inside a CSS-scrollable
    // container, suppress pull-to-refresh for the whole gesture even if no
    // scroll event fires (e.g. inner element already at scrollTop=0).
    document.addEventListener('touchstart', function(e) {
        if (typeof androidApp === 'undefined') return;
        try {
            androidApp.setTouchOnInnerScrollable(findScrollableParent(e.target) !== null);
        } catch (ex) {}
    }, true);

    document.addEventListener('touchend', function() {
        if (typeof androidApp === 'undefined') return;
        try { androidApp.setTouchOnInnerScrollable(false); } catch (ex) {}
    }, true);

    document.addEventListener('touchcancel', function() {
        if (typeof androidApp === 'undefined') return;
        try { androidApp.setTouchOnInnerScrollable(false); } catch (ex) {}
    }, true);

    // Intersect the scrollport with the screen, then trim overlapping bars.
    // Probe only the edges at turn time, so expanding a chat composer or hiding
    // a header takes effect without tracking changes across the whole DOM.
    function readingArea(scroller, v) {
        var top = v.offsetTop, bottom = top + v.height;
        var left = v.offsetLeft, right = left + v.width;
        if (scroller) {
            var rect = scroller.getBoundingClientRect();
            var y = rect.top + scroller.clientTop;
            top = Math.max(top, y);
            bottom = Math.min(bottom, y + scroller.clientHeight);
            left = Math.max(left, rect.left);
            right = Math.min(right, rect.right);
        }

        var start = top, end = bottom;
        var width = right - left, height = bottom - top;
        var seen = new Set();
        function probe(x, y) {
            var el = document.elementFromPoint(x, y);
            // A sibling covering an inner scrollport stays still even when it
            // uses ordinary flow or absolute positioning (e.g. a chat footer).
            var outside = scroller && el && !scroller.contains(el);
            for (; el && el !== scroller && el !== document.body; el = el.parentElement) {
                if (seen.has(el) || (outside && el.contains(scroller))) break;
                seen.add(el);
                var style = window.getComputedStyle(el);
                if (!outside && style.position !== 'fixed' && style.position !== 'sticky') continue;
                var r = el.getBoundingClientRect();
                // Ignore floating icons, side rails and full-screen wrappers.
                if (r.width < width * 0.5 || r.height > height * 0.5 || style.opacity === '0') continue;
                if (r.top <= start + 32 && r.bottom < bottom) start = Math.max(start, r.bottom);
                else if (r.bottom >= end - 32 && r.top > top) end = Math.min(end, r.top);
            }
        }
        // The second probe reaches rounded/inset bars and stacked controls.
        for (var i = 0; i < 2; i++) {
            var inset = Math.min(i ? 36 : 2, (end - start) / 4);
            probe(left + width * 0.35, start + inset);
            probe(left + width * 0.65, end - inset);
        }
        return end > start ? [start, end] : [top, bottom];
    }

    window.__einkbroPageScroll = function(direction, offsetPercent, offsetFraction) {
        var v = viewport();
        if (!v.height) return "false";
        var scrollable = findInnerScrollable();
        var area = readingArea(scrollable, v);
        // Use viewport-relative coordinates for both the marker and native
        // page scroll. A short inner panel is not the whole WebView.
        var bounds = [(area[0] - v.offsetTop) / v.height, (area[1] - v.offsetTop) / v.height];
        if (!scrollable) return "page:" + bounds.join(":");

        var height = area[1] - area[0];
        if (height <= 0) return "false";
        var step = height * (1 - offsetPercent) - offsetFraction * v.height;
        if (step <= 0) {
            step = Math.max(1, Math.floor(height * 0.5));
        }
        var before = scrollable.scrollTop;
        scrollable.scrollBy({
            top: direction * Math.min(height, step),
            left: 0,
            behavior: 'instant'
        });
        var moved = (scrollable.scrollTop - before) / v.height;
        return "inner:" + bounds.join(":") + ":" + moved;
    };

    window.__einkbroScrollToTop = function() {
        var scrollable = findInnerScrollable();
        if (scrollable) {
            scrollable.scrollTo({ top: 0, behavior: 'auto' });
        }
    };
})();
