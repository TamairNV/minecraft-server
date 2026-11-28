// Guide page: a spinning 3D Chunk Loader (lodestone textures from the game), its recipe and the plugin's limits.
(() => {
  const cube = document.getElementById('cube');
  const stage = document.getElementById('stage');
  const still = window.matchMedia('(prefers-reduced-motion: reduce)');
  let yaw = -35, pitch = -22, drag = null, last = performance.now();

  const tex = (name) => `url("/api/texture/block/${name}.png")`;
  cube.style.setProperty('--top', tex('lodestone_top'));
  cube.style.setProperty('--side', tex('lodestone_side'));

  const draw = () => { cube.style.transform = `rotateX(${pitch}deg) rotateY(${yaw}deg)`; };
  const frame = (t) => {
    if (!drag && !still.matches) yaw += (t - last) * 0.018;  // one turn in ~20 s
    last = t;
    draw();
    requestAnimationFrame(frame);
  };
  draw();
  requestAnimationFrame(frame);

  stage.addEventListener('pointerdown', (e) => {
    drag = { x: e.clientX, y: e.clientY, yaw, pitch };
    stage.setPointerCapture(e.pointerId);
  });
  stage.addEventListener('pointermove', (e) => {
    if (!drag) return;
    yaw = drag.yaw + (e.clientX - drag.x) * 0.5;
    pitch = Math.max(-80, Math.min(80, drag.pitch - (e.clientY - drag.y) * 0.5));
  });
  const stop = () => { drag = null; };
  stage.addEventListener('pointerup', stop);
  stage.addEventListener('pointercancel', stop);
  stage.addEventListener('keydown', (e) => {
    const step = { ArrowLeft: [-15, 0], ArrowRight: [15, 0], ArrowUp: [0, 10], ArrowDown: [0, -10] }[e.key];
    if (!step) return;
    e.preventDefault();
    yaw += step[0];
    pitch = Math.max(-80, Math.min(80, pitch + step[1]));
  });

  const chunks = (radius) => {
    const n = radius * 2 + 1;
    const grid = document.getElementById('chunks');
    grid.style.setProperty('--n', n);
    grid.replaceChildren(...Array.from({ length: n * n }, (_, i) => itemEl('span', i === (n * n - 1) / 2 ? 'mid' : '')));
    document.querySelectorAll('[data-area]').forEach((e) => { e.textContent = `${n}×${n}`; });
  };

  const recipe = (items) => {
    const grid = document.getElementById('recipe');
    grid.replaceChildren(...items.map((id) => {
      if (!id) { const s = itemEl('span', 'slot'); s.setAttribute('aria-hidden', 'true'); return s; }
      return slotsFor([{ item: id, count: 1 }]).firstChild;
    }));
  };

  const show = (g) => {
    recipe(g.recipe);
    chunks(g.radius);
    document.querySelectorAll('[data-per]').forEach((e) => { e.textContent = g.per_player; });
    document.querySelectorAll('[data-max]').forEach((e) => { e.textContent = g.max_total; });
    document.querySelectorAll('[data-afk]').forEach((e) => { e.textContent = g.afk_minutes; });
  };

  show({ recipe: ['obsidian', 'diamond', 'obsidian', 'diamond', 'ender_pearl', 'diamond', 'obsidian', 'diamond', 'obsidian'],
    radius: 1, per_player: 2, max_total: 20, afk_minutes: 5 });
  fetch('/api/guide').then((r) => (r.ok ? r.json() : null)).then((g) => { if (g) show(g); }).catch(() => {});
})();
