const { loadAsset } = require('../helpers/loadScripts');

// jsdom has no layout engine. Supply rectangles and hit tests in CSS pixels.
let layers;
function box(top, bottom, position = 'static', parent = document.body, width = 600) {
  const node = document.createElement('div');
  parent.appendChild(node);
  node.style.position = position;
  node.getBoundingClientRect = () => ({
    top, bottom, left: 0, right: width, width, height: bottom - top,
  });
  layers.unshift(node);
  return node;
}

function panel(top, bottom) {
  const node = box(top, bottom);
  node.style.overflowY = 'auto';
  Object.defineProperties(node, {
    clientHeight: { value: bottom - top },
    scrollHeight: { value: 3000 },
  });
  node.scrollBy = ({ top, behavior }) => {
    expect(behavior).toBe('instant');
    node.scrollTop = Math.max(0, Math.min(node.scrollTop + top, node.scrollHeight - node.clientHeight));
  };
  return node;
}

beforeAll(() => window.eval(loadAsset('fix_scrolling.js')));

beforeEach(() => {
  document.body.replaceChildren();
  layers = [];
  window.visualViewport = { offsetLeft: 0, offsetTop: 0, height: 1000, width: 600 };
  document.elementFromPoint = (x, y) => layers.find(node => {
    const r = node.getBoundingClientRect();
    return x < r.right && y >= r.top && y < r.bottom;
  }) || document.body;
});

test('document scroll excludes fixed and sticky bars but ignores normal flow and small buttons', () => {
  box(0, 90);
  box(920, 1000, 'fixed', document.body, 80);
  expect(window.__einkbroPageScroll(1, 0, 0)).toBe('page:0:1');
  box(0, 60, 'sticky');
  box(840, 1000, 'fixed');
  expect(window.__einkbroPageScroll(1, 0, 0)).toBe('page:0.06:0.84');
});

test('chat panel excludes overlapping controls and updates when the input grows', () => {
  const chat = panel(50, 950);
  box(50, 100, 'sticky', chat);
  const footer = box(800, 950, 'absolute');
  box(820, 880, 'static', footer);
  expect(window.__einkbroPageScroll(1, 0.1, 0)).toBe('inner:0.1:0.8:0.63');
  expect(chat.scrollTop).toBe(630);
  box(700, 950, 'absolute');
  expect(window.__einkbroPageScroll(-1, 0, 0.08)).toBe('inner:0.1:0.7:-0.52');
  expect(chat.scrollTop).toBe(110);
  expect(window.__einkbroPageScroll(-1, 0, 0.08)).toBe('inner:0.1:0.7:-0.11');
});

test('bars outside the panel are not deducted twice', () => {
  panel(100, 800);
  box(0, 100, 'fixed');
  box(800, 1000, 'fixed');
  expect(window.__einkbroPageScroll(1, 0, 0.05)).toBe('inner:0.1:0.8:0.65');
});

test('clip to the visual viewport and keep dp overlap relative to its zoomed height', () => {
  window.visualViewport = { offsetLeft: 0, offsetTop: 100, height: 500, width: 300 };
  const chat = panel(0, 900);
  box(510, 590, 'fixed');
  expect(window.__einkbroPageScroll(1, 0, 0.1)).toBe('inner:0:0.82:0.72');
  expect(chat.scrollTop).toBe(360);
});
