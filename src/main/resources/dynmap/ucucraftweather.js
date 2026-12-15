/*
 * UCUCraft Weather: Windy-style Wind and Fog layers for Dynmap.
 * Installed by the UcucraftWeather plugin into Dynmap's web/js folder. Enable it with
 *   - class: org.dynmap.ClientComponent
 *     type: ucucraftweather
 * under components in plugins/dynmap/configuration.txt. Optional keys: show-wind, show-fog
 * (layers on at load), refresh (seconds), opacity (wind colour 0..1), fog-opacity, particles
 * (density multiplier).
 * Data comes from ucucraft/weather_<world>.json, written by the plugin every few seconds.
 */
componentconstructors['ucucraftweather'] = function(dynmap, configuration) {
	var map = dynmap.map;
	var refresh = Math.max(5, Number(configuration.refresh || 15)) * 1000;
	var opacity = configuration.opacity !== undefined ? Number(configuration.opacity) : 0.62;
	var fogOpacity = configuration['fog-opacity'] !== undefined ? Number(configuration['fog-opacity']) : 0.8;
	var density = configuration.particles !== undefined ? Number(configuration.particles) : 1;
	var STALE = 10 * 60 * 1000;

	// Windy-like wind palette by strength (1 = 100 %).
	var STOPS = [
		[0.00, [98, 113, 183]], [0.10, [57, 97, 159]], [0.20, [74, 148, 169]], [0.30, [77, 141, 123]],
		[0.45, [83, 165, 83]], [0.60, [53, 159, 53]], [0.75, [167, 157, 81]], [0.90, [159, 127, 58]],
		[1.10, [161, 108, 92]], [1.35, [129, 58, 78]], [1.70, [175, 80, 136]], [2.20, [117, 74, 147]],
		[2.60, [109, 97, 163]]
	];
	var LUT_MAX = 2.6, LUT = buildLut();

	function buildLut() {
		var lut = new Uint8ClampedArray(256 * 3);
		for (var n = 0; n < 256; n++) {
			var s = n / 255 * LUT_MAX, j = 1;
			while (j < STOPS.length - 1 && STOPS[j][0] < s) j++;
			var a = STOPS[j - 1], b = STOPS[j], t = Math.max(0, Math.min(1, (s - a[0]) / (b[0] - a[0])));
			for (var c = 0; c < 3; c++) lut[n * 3 + c] = a[1][c] + (b[1][c] - a[1][c]) * t;
		}
		return lut;
	}

	function bytes(b64) {
		var raw = atob(b64), out = new Uint8Array(raw.length);
		for (var i = 0; i < raw.length; i++) out[i] = raw.charCodeAt(i);
		return out;
	}

	function hex(c) {
		var v = parseInt(String(c).replace('#', ''), 16);
		return [(v >> 16) & 255, (v >> 8) & 255, v & 255];
	}

	function fileName(world) {
		return 'weather_' + String(world).replace(/[^A-Za-z0-9_.-]/g, '_') + '.json';
	}

	var data = null, loadingWorld = null;

	function decode(d) {
		var n = d.nx * d.nz, u = bytes(d.u), v = bytes(d.v), f = bytes(d.fog), k = bytes(d.kind);
		d.U = new Float32Array(n);
		d.V = new Float32Array(n);
		d.F = new Float32Array(n);
		for (var i = 0; i < n; i++) {
			d.U[i] = ((u[i] << 24) >> 24) / d.scale;
			d.V[i] = ((v[i] << 24) >> 24) / d.scale;
			d.F[i] = f[i] / 255;
		}
		d.K = k;
		d.colors = d.kinds.map(function(kind) { return hex(kind[1]); });
		d.x1 = d.x0 + d.nx * d.step;
		d.z1 = d.z0 + d.nz * d.step;
		return d;
	}

	function load() {
		var world = dynmap.world && dynmap.world.name;
		if (!world) return;
		loadingWorld = world;
		$.ajax({ url: 'ucucraft/' + fileName(world), dataType: 'json', cache: false })
			.done(function(d) {
				if (!dynmap.world || dynmap.world.name !== world) return;
				data = (d && d.world === world && Date.now() - d.time < STALE) ? decode(d) : null;
				changed(false);
			})
			.fail(function() {
				if (dynmap.world && dynmap.world.name === world) { data = null; changed(false); }
			});
	}

	/** Bilinear sample at a block position, or null outside the data. out = [u, v, fog, kind, r, g, b]. */
	function wind(x, z, out) {
		var d = data;
		if (!d || x < d.x0 || z < d.z0 || x >= d.x1 || z >= d.z1) return null;
		var gx = (x - d.x0) / d.step - 0.5, gz = (z - d.z0) / d.step - 0.5;
		var i0 = Math.max(0, Math.min(d.nx - 1, Math.floor(gx))), k0 = Math.max(0, Math.min(d.nz - 1, Math.floor(gz)));
		var i1 = Math.min(d.nx - 1, i0 + 1), k1 = Math.min(d.nz - 1, k0 + 1);
		var tx = Math.max(0, Math.min(1, gx - i0)), tz = Math.max(0, Math.min(1, gz - k0));
		var a = k0 * d.nx + i0, b = k0 * d.nx + i1, c = k1 * d.nx + i0, e = k1 * d.nx + i1;
		var w0 = (1 - tx) * (1 - tz), w1 = tx * (1 - tz), w2 = (1 - tx) * tz, w3 = tx * tz;
		out[0] = d.U[a] * w0 + d.U[b] * w1 + d.U[c] * w2 + d.U[e] * w3;
		out[1] = d.V[a] * w0 + d.V[b] * w1 + d.V[c] * w2 + d.V[e] * w3;
		out[2] = d.F[a] * w0 + d.F[b] * w1 + d.F[c] * w2 + d.F[e] * w3;
		// Fog colour: the corners' profile colours weighted by their fog, so kinds blend at their edges.
		var f0 = w0 * d.F[a], f1 = w1 * d.F[b], f2 = w2 * d.F[c], f3 = w3 * d.F[e], sum = f0 + f1 + f2 + f3;
		var best = a, top = f0;
		if (f1 > top) { top = f1; best = b; }
		if (f2 > top) { top = f2; best = c; }
		if (f3 > top) { top = f3; best = e; }
		out[3] = d.K[best];
		if (sum > 1e-6) {
			var ca = d.colors[d.K[a]] || d.colors[0], cb = d.colors[d.K[b]] || d.colors[0];
			var cc = d.colors[d.K[c]] || d.colors[0], ce = d.colors[d.K[e]] || d.colors[0];
			for (var n = 0; n < 3; n++) out[4 + n] = (ca[n] * f0 + cb[n] * f1 + cc[n] * f2 + ce[n] * f3) / sum;
		} else {
			out[4] = out[5] = out[6] = 196;
		}
		return out;
	}

	// Screen <-> world. Dynmap projections are affine at a fixed height, so three points define both ways.
	var view = null;

	function computeView() {
		var proj = dynmap.getProjection && dynmap.getProjection();
		if (!proj || !dynmap.world) return null;
		var y = (dynmap.world.sealevel || 63) + 1;
		function at(x, z) { return map.latLngToContainerPoint(proj.fromLocationToLatLng({ x: x, y: y, z: z })); }
		var o = at(0, 0), px = at(1024, 0), pz = at(0, 1024);
		var ax = [(px.x - o.x) / 1024, (px.y - o.y) / 1024], az = [(pz.x - o.x) / 1024, (pz.y - o.y) / 1024];
		var det = ax[0] * az[1] - az[0] * ax[1];
		if (!isFinite(det) || Math.abs(det) < 1e-12) return null;
		var size = map.getSize();
		return { o: [o.x, o.y], ax: ax, az: az, det: det, w: size.x, h: size.y };
	}

	function toScreen(v, x, z, out) {
		out[0] = v.o[0] + x * v.ax[0] + z * v.az[0];
		out[1] = v.o[1] + x * v.ax[1] + z * v.az[1];
		return out;
	}

	function toWorld(v, sx, sy, out) {
		var dx = sx - v.o[0], dy = sy - v.o[1];
		out[0] = (dx * v.az[1] - dy * v.az[0]) / v.det;
		out[1] = (v.ax[0] * dy - v.ax[1] * dx) / v.det;
		return out;
	}

	var pane = map.createPane('ucucraftWeather');
	pane.style.zIndex = 350;
	pane.style.pointerEvents = 'none';

	function makeCanvas() {
		var c = L.DomUtil.create('canvas', 'leaflet-zoom-hide');
		c.style.position = 'absolute';
		c.style.pointerEvents = 'none';
		return c;
	}

	function place(canvas) {
		var size = map.getSize();
		if (canvas.width !== size.x || canvas.height !== size.y) {
			canvas.width = size.x;
			canvas.height = size.y;
		}
		L.DomUtil.setPosition(canvas, map.containerPointToLayerPoint([0, 0]));
	}

	/** Paints a field at quarter resolution, then scales it up smoothly. */
	function paint(canvas, pixel) {
		place(canvas);
		var ctx = canvas.getContext('2d');
		ctx.clearRect(0, 0, canvas.width, canvas.height);
		if (!data || !view) return;
		var cell = 4, w = Math.ceil(view.w / cell), h = Math.ceil(view.h / cell);
		var small = document.createElement('canvas');
		small.width = w;
		small.height = h;
		var sctx = small.getContext('2d'), img = sctx.createImageData(w, h), px = img.data;
		var pos = [0, 0], s = [0, 0, 0, 0, 0, 0, 0];
		for (var j = 0; j < h; j++)
			for (var i = 0; i < w; i++) {
				toWorld(view, i * cell + cell / 2, j * cell + cell / 2, pos);
				if (!wind(pos[0], pos[1], s)) continue;
				pixel(s, px, (j * w + i) * 4);
			}
		sctx.putImageData(img, 0, 0);
		ctx.imageSmoothingEnabled = true;
		ctx.drawImage(small, 0, 0, w * cell, h * cell);
	}

	function windPixel(s, px, o) {
		var n = Math.min(255, Math.round(Math.sqrt(s[0] * s[0] + s[1] * s[1]) / LUT_MAX * 255)) * 3;
		px[o] = LUT[n];
		px[o + 1] = LUT[n + 1];
		px[o + 2] = LUT[n + 2];
		px[o + 3] = 255 * opacity;
	}

	function fogPixel(s, px, o) {
		if (s[2] < 0.02) return;
		px[o] = s[4];
		px[o + 1] = s[5];
		px[o + 2] = s[6];
		px[o + 3] = 255 * fogOpacity * Math.pow(Math.min(1, s[2]), 0.8);
	}

	// Animated streamlines.
	var particles = [], frame = null, trails = null, moving = false;

	function spawn(p) {
		var pos = toWorld(view, Math.random() * view.w, Math.random() * view.h, [0, 0]);
		p.x = pos[0];
		p.z = pos[1];
		p.age = Math.floor(Math.random() * 60);
		p.life = 50 + Math.floor(Math.random() * 70);
		return p;
	}

	function resetParticles() {
		particles = [];
		if (!view || !data) return;
		var n = Math.min(5000, Math.round(view.w * view.h / 900 * density));
		for (var i = 0; i < n; i++) particles.push(spawn({}));
	}

	function animate() {
		frame = null;
		if (!windLayer.active || !trails || !data || !view || moving) return;
		if (!document.hidden) step();
		frame = requestAnimationFrame(animate);
	}

	function step() {
		var ctx = trails.getContext('2d');
		ctx.globalCompositeOperation = 'destination-in';
		ctx.fillStyle = 'rgba(0, 0, 0, 0.9)';
		ctx.fillRect(0, 0, trails.width, trails.height);
		ctx.globalCompositeOperation = 'source-over';
		ctx.strokeStyle = 'rgba(255, 255, 255, 0.78)';
		ctx.lineWidth = 1.1;
		ctx.beginPath();
		var s = [0, 0, 0, 0, 0, 0, 0], a = [0, 0], b = [0, 0];
		for (var i = 0; i < particles.length; i++) {
			var p = particles[i];
			if (++p.age > p.life || !wind(p.x, p.z, s)) { spawn(p); continue; }
			var speed = Math.sqrt(s[0] * s[0] + s[1] * s[1]);
			var sx = s[0] * view.ax[0] + s[1] * view.az[0], sy = s[0] * view.ax[1] + s[1] * view.az[1];
			var screen = Math.sqrt(sx * sx + sy * sy);
			if (speed < 0.005 || screen < 1e-9) continue;
			// Screen speed follows wind strength, the same at every zoom: 100 % moves 1.8 px a frame.
			var t = 1.8 * speed / screen;
			toScreen(view, p.x, p.z, a);
			p.x += s[0] * t;
			p.z += s[1] * t;
			toScreen(view, p.x, p.z, b);
			if (b[0] < 0 || b[1] < 0 || b[0] > view.w || b[1] > view.h) { spawn(p); continue; }
			ctx.moveTo(a[0], a[1]);
			ctx.lineTo(b[0], b[1]);
		}
		ctx.stroke();
	}

	function stop() {
		if (frame) cancelAnimationFrame(frame);
		frame = null;
	}

	function start() {
		stop();
		if (windLayer.active && trails && data && view && !moving) frame = requestAnimationFrame(animate);
	}

	var WeatherLayer = L.Layer.extend({
		initialize: function(name) { this.name = name; this.active = false; },
		onAdd: function() {
			this.active = true;
			this.canvas = makeCanvas();
			pane.appendChild(this.canvas);
			if (this === windLayer) {
				trails = makeCanvas();
				pane.appendChild(trails);
			}
			changed(true);
		},
		onRemove: function() {
			this.active = false;
			if (this.canvas) L.DomUtil.remove(this.canvas);
			this.canvas = null;
			if (this === windLayer) {
				stop();
				if (trails) L.DomUtil.remove(trails);
				trails = null;
			}
			legend.update();
		}
	});

	var windLayer = new WeatherLayer('wind'), fogLayer = new WeatherLayer('fog');

	/** Redraws everything after a move, a new map or new data. */
	function changed(geometry) {
		view = computeView();
		if (fogLayer.active && fogLayer.canvas) paint(fogLayer.canvas, fogPixel);
		if (windLayer.active && windLayer.canvas) {
			paint(windLayer.canvas, windPixel);
			if (trails) {
				place(trails);
				trails.getContext('2d').clearRect(0, 0, trails.width, trails.height);
			}
			if (geometry || particles.length === 0) resetParticles();
			start();
		}
		legend.update();
	}

	// Legend and a readout under the pointer, shown with the Wind layer.
	var Legend = L.Control.extend({
		options: { position: 'bottomleft' },
		onAdd: function() {
			var div = L.DomUtil.create('div', 'ucucraft-weather-legend');
			div.style.cssText = 'background:rgba(20,22,28,0.78);color:#fff;font:12px/1.35 sans-serif;'
				+ 'padding:6px 8px;border-radius:6px;min-width:250px;display:none;pointer-events:none';
			var stops = [];
			for (var i = 0; i < STOPS.length; i++) {
				var c = STOPS[i][1];
				stops.push('rgb(' + c.join(',') + ') ' + Math.round(STOPS[i][0] / LUT_MAX * 100) + '%');
			}
			var ticks = [0, 25, 50, 75, 100, 150, 200].map(function(v) {
				return '<span style="position:absolute;left:' + (v / 100 / LUT_MAX * 100) + '%;transform:translateX(-50%)">' + v + '</span>';
			}).join('');
			div.innerHTML = '<div class="uw-here" style="margin-bottom:4px;min-height:16px"></div>'
				+ '<div style="display:flex;align-items:center;gap:6px"><span>Wind %</span><div style="flex:1">'
				+ '<div style="height:9px;border-radius:3px;background:linear-gradient(to right,' + stops.join(',') + ')"></div>'
				+ '<div style="position:relative;height:14px;font-size:10px;opacity:0.85">' + ticks + '</div></div></div>';
			this.here = div.querySelector('.uw-here');
			this.div = div;
			return div;
		},
		update: function() {
			if (!this.div) return;
			var show = (windLayer.active || fogLayer.active) && !!data;
			this.div.style.display = show ? 'block' : 'none';
			if (!show) this.here.textContent = '';
		}
	});
	var legend = new Legend();
	map.addControl(legend);

	var COMPASS = ['N', 'NE', 'E', 'SE', 'S', 'SW', 'W', 'NW'];
	map.on('mousemove', function(e) {
		if (!legend.here || !data || !view || !(windLayer.active || fogLayer.active)) return;
		var pos = toWorld(view, e.containerPoint.x, e.containerPoint.y, [0, 0]), s = [0, 0, 0, 0, 0, 0, 0];
		if (!wind(pos[0], pos[1], s)) { legend.here.textContent = ''; return; }
		var speed = Math.sqrt(s[0] * s[0] + s[1] * s[1]);
		var heading = (Math.atan2(s[0], -s[1]) * 180 / Math.PI + 360) % 360;
		var text = 'Wind ' + Math.round(speed * 100) + '% toward ' + COMPASS[Math.round(heading / 45) % 8];
		if (speed >= (data.windy || 0.65)) text += ' · windy';
		if (s[2] >= 0.05) text += ' · fog ' + Math.round(s[2] * 100) + '% (' + String(data.kinds[s[3]] ? data.kinds[s[3]][0] : 'mist').replace(/_/g, ' ') + ')';
		legend.here.textContent = text;
	});

	map.on('movestart zoomstart', function() { moving = true; stop(); });
	map.on('zoomstart', function() {
		if (trails) trails.getContext('2d').clearRect(0, 0, trails.width, trails.height);
	});
	map.on('moveend zoomend resize viewreset', function() { moving = false; changed(true); });
	$(dynmap).bind('mapchanged', function() { changed(true); });
	$(dynmap).bind('worldchanged', function() { data = null; changed(true); load(); });

	dynmap.addToLayerSelector(windLayer, 'Wind', 20);
	dynmap.addToLayerSelector(fogLayer, 'Fog', 21);
	if (configuration['show-fog'] === true || configuration['show-fog'] === 'true') map.addLayer(fogLayer);
	if (configuration['show-wind'] === true || configuration['show-wind'] === 'true') map.addLayer(windLayer);

	load();
	setInterval(load, refresh);
};
