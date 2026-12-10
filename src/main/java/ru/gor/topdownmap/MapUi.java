package ru.gor.topdownmap;

public final class MapUi {
    public static final String INDEX = """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>GOR Top-down Map</title>
              <style>
                html, body { margin: 0; width: 100%; height: 100%; overflow: hidden; background: #111827; color: #e5e7eb; font-family: system-ui, sans-serif; }
                #map { position: absolute; inset: 0; cursor: grab; }
                #map.dragging { cursor: grabbing; }
                #toolbar { position: absolute; z-index: 2; top: 12px; left: 12px; display: flex; gap: 8px; padding: 8px; background: rgba(17,24,39,.88); border-radius: 8px; box-shadow: 0 4px 16px #0008; }
                select, button { padding: 8px 10px; border: 1px solid #475569; border-radius: 6px; background: #1f2937; color: #f8fafc; }
                #status { position: absolute; z-index: 2; right: 12px; bottom: 12px; padding: 6px 10px; background: rgba(17,24,39,.88); border-radius: 6px; font-size: 13px; }
                #credits { position: absolute; z-index: 2; left: 12px; bottom: 12px; padding: 6px 10px; background: rgba(17,24,39,.88); border-radius: 6px; font-size: 12px; }
                .marker { position: absolute; z-index: 1; transform: translate(-50%, -50%); pointer-events: none; }
                .marker .dot { width: 12px; height: 12px; margin: auto; border: 2px solid white; border-radius: 50%; background: #22c55e; box-shadow: 0 1px 5px #000; }
                .marker .name { margin-top: 3px; padding: 2px 5px; border-radius: 4px; background: #111827cc; white-space: nowrap; font-size: 12px; }
              </style>
            </head>
            <body>
              <div id="toolbar"><select id="world"></select><button id="reset">Reset view</button></div>
              <canvas id="map"></canvas>
              <div id="status">Loading...</div>
              <div id="credits">Created by Castor+Copilot for SUSI · <a href="https://github.com/Predat0r42/gor-topdown-map" target="_blank" rel="noopener noreferrer">original repository</a></div>
              <script>
                const canvas = document.querySelector('#map');
                const context = canvas.getContext('2d');
                const worldSelect = document.querySelector('#world');
                const status = document.querySelector('#status');
                const tileSize = 128;
                let world = 'minecraft:overworld';
                let zoom = 0;
                let centerX = 0;
                let centerZ = 0;
                let dragging = false;
                let dragX = 0;
                let dragZ = 0;
                let players = [];
                const tiles = new Map();

                function resize() {
                  const ratio = window.devicePixelRatio || 1;
                  canvas.width = innerWidth * ratio;
                  canvas.height = innerHeight * ratio;
                  canvas.style.width = innerWidth + 'px';
                  canvas.style.height = innerHeight + 'px';
                  context.setTransform(ratio, 0, 0, ratio, 0, 0);
                  draw();
                }

                function scale() {
                  return Math.pow(2, zoom);
                }

                function worldToScreen(x, z) {
                  const s = scale();
                  return [innerWidth / 2 + (x - centerX) * s, innerHeight / 2 + (z - centerZ) * s];
                }

                function tileKey(tileX, tileZ) {
                  return world + ':' + tileX + ':' + tileZ;
                }

                function tileUrl(tileX, tileZ) {
                  const parts = world.split(':');
                  return '/tiles/' + encodeURIComponent(parts[0]) + '/' + encodeURIComponent(parts[1]) + '/' + tileX + '/' + tileZ + '.png';
                }

                function draw() {
                  context.clearRect(0, 0, innerWidth, innerHeight);
                  context.fillStyle = '#0f172a';
                  context.fillRect(0, 0, innerWidth, innerHeight);
                  const s = scale();
                  const renderedSize = tileSize * s;
                  const firstX = Math.floor((centerX - innerWidth / (2 * s)) / tileSize);
                  const lastX = Math.ceil((centerX + innerWidth / (2 * s)) / tileSize);
                  const firstZ = Math.floor((centerZ - innerHeight / (2 * s)) / tileSize);
                  const lastZ = Math.ceil((centerZ + innerHeight / (2 * s)) / tileSize);

                  for (let tileX = firstX; tileX <= lastX; tileX++) {
                    for (let tileZ = firstZ; tileZ <= lastZ; tileZ++) {
                      const key = tileKey(tileX, tileZ);
                      let image = tiles.get(key);
                      if (!image) {
                        image = new Image();
                        image.onload = draw;
                        image.src = tileUrl(tileX, tileZ);
                        tiles.set(key, image);
                      }
                      if (image.complete && image.naturalWidth) {
                        const point = worldToScreen(tileX * tileSize, tileZ * tileSize);
                        context.drawImage(image, point[0], point[1], renderedSize, renderedSize);
                      }
                    }
                  }

                  document.querySelectorAll('.marker').forEach(marker => marker.remove());
                  for (const player of players) {
                    if (player.world !== world) continue;
                    const point = worldToScreen(player.x, player.z);
                    if (point[0] < -50 || point[1] < -50 || point[0] > innerWidth + 50 || point[1] > innerHeight + 50) continue;
                    const marker = document.createElement('div');
                    marker.className = 'marker';
                    marker.style.left = point[0] + 'px';
                    marker.style.top = point[1] + 'px';
                    marker.innerHTML = '<div class="dot"></div><div class="name"></div>';
                    marker.querySelector('.name').textContent = player.name;
                    document.body.append(marker);
                  }
                  status.textContent = world + ' · ' + Math.round(centerX) + ', ' + Math.round(centerZ) + ' · zoom ' + zoom;
                }

                async function refresh() {
                  const worlds = await fetch('/api/worlds').then(response => response.json());
                  if (!worldSelect.options.length) {
                    for (const item of worlds) {
                      const option = document.createElement('option');
                      option.value = item.id;
                      option.textContent = item.name;
                      worldSelect.append(option);
                    }
                    if (worlds.length) world = worldSelect.value;
                  }
                  players = await fetch('/api/players').then(response => response.json());
                  draw();
                }

                canvas.addEventListener('mousedown', event => {
                  dragging = true;
                  dragX = event.clientX;
                  dragZ = event.clientY;
                  canvas.classList.add('dragging');
                });
                window.addEventListener('mousemove', event => {
                  if (!dragging) return;
                  centerX -= (event.clientX - dragX) / scale();
                  centerZ -= (event.clientY - dragZ) / scale();
                  dragX = event.clientX;
                  dragZ = event.clientY;
                  draw();
                });
                window.addEventListener('mouseup', () => {
                  dragging = false;
                  canvas.classList.remove('dragging');
                });
                canvas.addEventListener('wheel', event => {
                  event.preventDefault();
                  zoom = Math.max(-2, Math.min(4, zoom + (event.deltaY < 0 ? 1 : -1)));
                  draw();
                }, { passive: false });
                worldSelect.addEventListener('change', () => {
                  world = worldSelect.value;
                  tiles.clear();
                  draw();
                });
                document.querySelector('#reset').addEventListener('click', () => {
                  centerX = 0;
                  centerZ = 0;
                  zoom = 0;
                  draw();
                });
                window.addEventListener('resize', resize);
                resize();
                refresh();
                setInterval(refresh, 5000);
              </script>
            </body>
            </html>
            """;

    private MapUi() {
    }
}
