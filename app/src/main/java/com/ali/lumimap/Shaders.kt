package com.ali.lumimap

object Shaders {

    // aTex carries (u*q, v*q, q) for perspective-correct quad warping.
    const val QUAD_VS = """
attribute vec2 aPos;
attribute vec3 aTex;
varying vec3 vTex;
void main() {
  vTex = aTex;
  gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

    private const val PRECISION = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
"""

    /** Shape + soft-edge mask shared by every surface shader (uShape 0 rect, 1 ellipse, 2 rounded, 3 triangle, 4 hexagon). */
    private const val MASK = """
uniform float uShape;
uniform float uFeather;
float shapeMask(vec2 uv) {
  float f = max(uFeather, 0.0015);
  float d;
  if (uShape < 0.5) {
    d = min(min(uv.x, 1.0 - uv.x), min(uv.y, 1.0 - uv.y));
  } else if (uShape < 1.5) {
    d = (1.0 - length((uv - 0.5) * 2.0)) * 0.5;
  } else if (uShape < 2.5) {
    vec2 q = abs(uv - 0.5) - vec2(0.35);
    d = 0.15 - (length(max(q, 0.0)) + min(max(q.x, q.y), 0.0));
  } else if (uShape < 3.5) {
    d = min(1.0 - uv.y, (uv.y - 2.0 * abs(uv.x - 0.5)) * 0.4472);
  } else {
    vec2 p = abs(uv - 0.5);
    d = min(0.5 - p.x, 0.5 - (p.x * 0.5 + p.y * 0.866)) ;
  }
  return smoothstep(0.0, f, d);
}
"""

    const val EFFECT_FS = PRECISION + MASK + """
varying vec3 vTex;
uniform float uTime;
uniform vec3 uColor;
uniform float uOpacity;
uniform int uEffect;
uniform float uCount;
uniform float uSeed;
uniform float uAspect;

float hash(vec2 p) {
  p = fract(p * vec2(123.34, 456.21));
  p += dot(p, p + 45.32);
  return fract(p.x * p.y);
}
float noise(vec2 p) {
  vec2 i = floor(p);
  vec2 f = fract(p);
  f = f * f * (3.0 - 2.0 * f);
  float a = hash(i);
  float b = hash(i + vec2(1.0, 0.0));
  float c = hash(i + vec2(0.0, 1.0));
  float d = hash(i + vec2(1.0, 1.0));
  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}
float fbm(vec2 p) {
  float v = 0.0;
  float a = 0.5;
  for (int i = 0; i < 4; i++) { v += a * noise(p); p *= 2.0; a *= 0.5; }
  return v;
}
vec3 hsv(float h, float s, float v) {
  vec3 k = clamp(abs(mod(h * 6.0 + vec3(0.0, 4.0, 2.0), 6.0) - 3.0) - 1.0, 0.0, 1.0);
  return v * mix(vec3(1.0), k, s);
}
vec3 pastel(vec2 uv) {
  return mix(vec3(0.76, 0.87, 1.0), vec3(1.0, 0.87, 0.93), clamp(uv.y * 0.8 + 0.08 * sin(uv.x * 3.0), 0.0, 1.0));
}
// shaded soft 3D ball (ellipse radii r); rgb + coverage
vec4 ball(vec2 uv, vec2 c, vec2 r, vec3 base) {
  vec2 d = (uv - c) / r;
  float rr = dot(d, d);
  if (rr > 1.0) return vec4(0.0);
  vec3 n = vec3(d, sqrt(1.0 - rr));
  vec3 ld = normalize(vec3(-0.45, -0.6, 0.65));
  float dif = max(dot(n, ld), 0.0);
  float sp = pow(max(dot(reflect(-ld, n), vec3(0.0, 0.0, 1.0)), 0.0), 30.0);
  return vec4(base * (0.5 + 0.6 * dif) + vec3(1.0) * sp * 0.35, smoothstep(1.0, 0.86, rr));
}
vec3 navy(vec2 uv) {
  float v = max(1.0 - length(uv - vec2(0.5, 0.45)) * 0.9, 0.0);
  return vec3(0.004, 0.012, 0.04) + vec3(0.01, 0.04, 0.12) * v;
}

void main() {
  vec2 uv = vTex.xy / vTex.z;
  float t = uTime;
  vec3 c = uColor;
  vec3 col = c;

  if (uEffect == 1) {
    col = hsv(fract(uv.x * 0.8 + uv.y * 0.3 - t * 0.15), 0.9, 1.0);
  } else if (uEffect == 2) {
    float v = sin(uv.x * 10.0 + t) + sin(uv.y * 10.0 + t * 1.3)
            + sin((uv.x + uv.y) * 10.0 + t * 0.7) + sin(length(uv - 0.5) * 14.0 - t * 2.0);
    col = hsv(fract(v * 0.125 + t * 0.05), 0.85, 1.0);
  } else if (uEffect == 3) {
    col = c * (0.1 + 0.9 * (0.5 + 0.5 * sin(t * 3.0)));
  } else if (uEffect == 4) {
    float b = fract(t * 0.4) * 1.4 - 0.2;
    float d = abs(uv.y - b);
    col = c * (smoothstep(0.15, 0.0, d) + 0.04);
  } else if (uEffect == 5) {
    vec2 e = min(uv, 1.0 - uv);
    float m = min(e.x, e.y);
    float glow = smoothstep(0.05, 0.0, m) + 0.5 * smoothstep(0.22, 0.0, m) * (0.6 + 0.4 * sin(t * 4.0));
    col = c * glow;
  } else if (uEffect == 6) {
    float w = sin(uv.x * 12.0 - t * 3.0 + sin(uv.y * 6.0 + t) * 1.5);
    col = mix(c * 0.08, c, smoothstep(-0.2, 0.9, w));
  } else if (uEffect == 7) {
    float n = fbm(vec2(uv.x * 5.0, uv.y * 4.0 + t * 1.6));
    float i = clamp(n * pow(max(uv.y, 0.0), 1.4) * 2.2, 0.0, 1.5);
    col = vec3(1.4 * i, 1.1 * i * i, 0.6 * i * i * i);
  } else if (uEffect == 8) {
    vec2 g = floor(uv * 8.0);
    float k = mod(g.x + g.y + floor(t * 1.5), 2.0);
    col = c * (0.05 + 0.95 * k);
  } else if (uEffect == 9) {
    vec2 g = abs(fract(uv * 10.0) - 0.5);
    float line = step(0.47, max(g.x, g.y));
    vec2 e = min(uv, 1.0 - uv);
    float border = step(min(e.x, e.y), 0.012);
    float cr = step(abs(uv.x - 0.5), 0.003) + step(abs(uv.y - 0.5), 0.003);
    float ring = step(abs(length(uv - 0.5) - 0.3), 0.004);
    vec3 tint = uv.x < 0.5 ? (uv.y < 0.5 ? vec3(1.0, 0.2, 0.2) : vec3(1.0, 0.9, 0.1))
                           : (uv.y < 0.5 ? vec3(0.2, 1.0, 0.3) : vec3(0.2, 0.4, 1.0));
    col = tint * 0.25 + vec3(0.6) * line + vec3(1.0) * clamp(border + cr + ring, 0.0, 1.0);
  } else if (uEffect == 10) {
    col = c * step(0.5, fract(t * 5.0));
  } else if (uEffect == 11) {
    vec2 g = floor(uv * vec2(40.0, 24.0));
    float h = hash(g);
    float tw = pow(0.5 + 0.5 * sin(t * 3.0 + h * 6.2831), 24.0);
    col = c * (tw * step(0.55, h) + 0.03);
  } else if (uEffect == 12) {
    vec2 p = uv - 0.5;
    float a = atan(p.y, p.x);
    float r = length(p);
    float rays = 0.5 + 0.5 * sin(a * 12.0 + t * 2.0);
    float rings = 0.5 + 0.5 * sin(r * 30.0 - t * 5.0);
    col = hsv(fract(a / 6.2831 + t * 0.1), 0.8, 1.0) * rays * rings;
  } else if (uEffect == 13) {
    float lvl = fract(t * 0.15);
    float edge = 1.0 - lvl + 0.015 * sin(uv.x * 18.0 + t * 5.0);
    float f = smoothstep(edge - 0.006, edge + 0.006, uv.y);
    col = c * (f + 0.03);
  } else if (uEffect == 14) {
    float x = floor(uv.x * 32.0);
    float sp = 0.25 + hash(vec2(x, 1.7)) * 0.6;
    float head = fract(t * sp + hash(vec2(x, 9.1)));
    float d = head - uv.y;
    float trail = d > 0.0 ? exp(-d * 7.0) : 0.0;
    float fl = step(0.35, hash(floor(uv * vec2(32.0, 44.0)) + floor(t * 10.0)));
    col = c * trail * (0.3 + 0.7 * fl) + vec3(0.9) * smoothstep(0.015, 0.0, abs(d));
  } else if (uEffect == 15) {
    col = hsv(fract(t * 0.08), 0.9, 1.0);
  } else if (uEffect == 16) {
    // Confetti - metallic blue pieces tumbling in 3D, 4 depth layers
    vec3 acc = navy(uv);
    for (int L = 0; L < 4; L++) {
      float fl = float(L);
      float sc = 22.0 - fl * 4.5;
      vec2 p = uv * vec2(sc, sc * 0.6);
      p.y -= t * (0.35 + fl * 0.3);
      p.x += sin(t * 0.5 + fl) * 0.5;
      vec2 id = floor(p);
      vec2 f = fract(p) - 0.5;
      float h = hash(id + fl * 17.0);
      if (h > 0.45) {
        float a = h * 20.0 + t * (h - 0.5) * 6.0;
        vec2 q = f - vec2(sin(t * 1.7 + h * 30.0) * 0.22, (hash(id + 3.1) - 0.5) * 0.35);
        q = mat2(cos(a), -sin(a), sin(a), cos(a)) * q;
        float cs = cos(t * (2.0 + h * 4.0) + h * 30.0);
        q.y /= max(abs(cs), 0.08);
        float soft = 0.02 + (3.0 - fl) * 0.015;
        float shape = smoothstep(0.16 + soft, 0.16 - soft, abs(q.x)) * smoothstep(0.07 + soft, 0.07 - soft, abs(q.y));
        vec3 base = h < 0.65 ? vec3(0.08, 0.3, 1.0) : (h < 0.82 ? vec3(0.35, 0.75, 1.0) : vec3(0.8, 0.88, 1.0));
        vec3 shaded = base * (0.3 + 0.7 * abs(cs)) + vec3(0.9, 0.95, 1.0) * pow(abs(cs), 12.0) * 0.9;
        acc = mix(acc, shaded * (0.45 + fl * 0.18), shape);
      }
    }
    col = acc;
  } else if (uEffect == 17) {
    // Balloons - glossy 3D spheres, far ones small and dim
    vec3 acc = navy(uv);
    vec3 ld = normalize(vec3(-0.45, -0.6, 0.65));
    for (int i = 0; i < 10; i++) {
      float fi = float(i);
      float dep = (fi + 1.0) / 10.0;
      float h = hash(vec2(fi, 4.2));
      float r = 0.045 + 0.06 * dep;
      float y = 1.0 + r * 2.5 - fract(t * (0.05 + 0.09 * dep) + h) * (1.0 + r * 5.0);
      float x = 0.06 + 0.88 * fract(h * 13.7 + fi * 0.37) + 0.025 * sin(t * 1.1 + fi * 2.0);
      float sy = uv.y - (y + r / 0.85);
      float str = step(0.0, sy) * step(sy, 0.22) * smoothstep(0.003, 0.0, abs(uv.x - x - 0.01 * sin(sy * 35.0 + t * 2.5)));
      acc = mix(acc, vec3(0.55, 0.65, 0.8) * dep, str * 0.5);
      vec2 d = (uv - vec2(x, y)) / r;
      d.y *= 0.85;
      float rr = dot(d, d);
      if (rr < 1.0) {
        vec3 n = vec3(d.x, d.y, sqrt(1.0 - rr));
        float dif = max(dot(n, ld), 0.0);
        float spec = pow(max(dot(reflect(-ld, n), vec3(0.0, 0.0, 1.0)), 0.0), 40.0);
        float rim = pow(1.0 - n.z, 2.5);
        float k = hash(vec2(fi, 2.2));
        vec3 base = k < 0.5 ? vec3(0.06, 0.32, 1.0) : (k < 0.75 ? vec3(0.25, 0.65, 1.0) : (k < 0.9 ? vec3(0.04, 0.14, 0.6) : vec3(0.75, 0.82, 0.95)));
        vec3 cc = base * (0.35 + 0.95 * dif) + vec3(1.0) * spec * 1.1 + vec3(0.35, 0.75, 1.0) * rim * 0.7;
        acc = mix(acc, cc * (0.65 + 0.35 * dep), smoothstep(1.0, 0.94, rr));
      }
    }
    col = acc;
  } else if (uEffect == 18) {
    // Fireworks - blue, ice and white bursts with gravity, flash and twinkle
    vec3 acc = navy(uv) * 0.7;
    for (int i = 0; i < 6; i++) {
      float fi = float(i);
      float period = 2.4 + fi * 0.31;
      float tt = t + fi * 1.1;
      float cyc = floor(tt / period);
      float lt = fract(tt / period) * period;
      vec2 seed = vec2(fi, cyc);
      float dep = 0.5 + 0.5 * hash(seed + 5.1);
      vec2 c0 = vec2(0.12 + 0.76 * hash(seed), 0.12 + 0.45 * hash(seed + 1.3));
      float k = hash(seed + 2.7);
      vec3 fc = k < 0.4 ? vec3(0.2, 0.5, 1.0) : (k < 0.7 ? vec3(0.45, 0.85, 1.0) : (k < 0.9 ? vec3(0.85, 0.92, 1.0) : vec3(0.1, 0.25, 1.0)));
      vec2 d = uv - c0;
      d.y -= lt * lt * 0.018;
      float r = length(d);
      float a = atan(d.y, d.x);
      float rad = max(lt * 0.3 * dep * (1.0 - 0.22 * lt), 0.001);
      float rays = pow(0.5 + 0.5 * cos(a * 20.0 + hash(seed) * 6.28), 24.0);
      float ring = smoothstep(0.025, 0.0, abs(r - rad)) + 0.4 * smoothstep(0.1, 0.0, abs(r - rad)) * step(r, rad);
      float trail = smoothstep(rad, rad * 0.4, r) * step(r, rad) * rays * 0.6;
      float fade = pow(max(0.0, 1.0 - lt / period * 1.05), 1.5);
      float tw = 0.55 + 0.45 * hash(floor(uv * 90.0) + floor(t * 14.0));
      acc += fc * (ring * (0.4 + rays * 3.0) + trail) * fade * tw * dep;
      acc += fc * smoothstep(0.12, 0.0, r) * smoothstep(0.35, 0.0, lt) * 0.8 * dep;
      acc += fc * smoothstep(rad * 1.4, 0.0, r) * 0.06 * fade;
    }
    col = acc;
  } else if (uEffect == 19) {
    // Candles - shaded 3D blue candles with silver spirals, real flames with blue base
    vec3 acc = navy(uv);
    float n = 5.0;
    float idx = floor(uv.x * n);
    float lx = (uv.x - (idx + 0.5) / n) * n;
    float w = 0.12;
    float inBody = step(abs(lx), w) * step(0.58, uv.y) * step(uv.y, 0.93);
    float nx = clamp(lx / w, -1.0, 1.0);
    float cyl = sqrt(1.0 - nx * nx);
    float stripe = smoothstep(0.45, 0.55, fract(uv.y * 10.0 + lx * 2.5));
    vec3 bodyC = mix(vec3(0.04, 0.2, 0.85), vec3(0.75, 0.85, 1.0), stripe * 0.7);
    vec3 shaded = bodyC * (0.25 + 0.85 * cyl) + vec3(1.0) * pow(max(0.0, 1.0 - abs(nx + 0.45) * 4.0), 3.0) * 0.5;
    acc = mix(acc, shaded, inBody);
    float plate = step(0.93, uv.y) * step(uv.y, 0.97);
    acc = mix(acc, vec3(0.45, 0.55, 0.72) * (0.6 + 0.4 * sin(uv.x * 3.14159)), plate);
    acc += vec3(0.6, 0.75, 1.0) * smoothstep(0.004, 0.0, abs(uv.y - 0.93)) * 0.8;
    acc = mix(acc, vec3(0.05), step(abs(lx), 0.015) * step(0.53, uv.y) * step(uv.y, 0.58));
    float fl = 0.88 + 0.12 * sin(t * 13.0 + idx * 2.1) + 0.06 * sin(t * 31.0 + idx);
    vec2 fp = vec2(lx + 0.04 * sin(t * 7.0 + idx * 3.0) * clamp((0.53 - uv.y) * 8.0, 0.0, 1.0), uv.y - 0.47);
    float e = length(fp / vec2(0.085, 0.11 * fl));
    float flame = smoothstep(1.0, 0.55, e);
    float core = smoothstep(0.65, 0.0, e);
    float baseBlue = smoothstep(0.0, 0.07, uv.y - 0.47);
    vec3 fcol = mix(vec3(1.0, 0.82, 0.45), vec3(0.3, 0.55, 1.0), baseBlue * 0.9);
    float glow = exp(-length(vec2(lx * 0.35, uv.y - 0.47)) * 4.5) * 0.5 * fl;
    acc += vec3(0.25, 0.45, 1.0) * glow * 0.6 + vec3(1.0, 0.8, 0.5) * glow * 0.2;
    acc = mix(acc, fcol, flame);
    acc = mix(acc, vec3(1.0, 0.98, 0.92), core * flame);
    col = acc;
  } else if (uEffect == 20) {
    // Party lights - blue bokeh with depth of field, sweeping beams, bulb string
    vec3 acc = navy(uv);
    for (int i = 0; i < 3; i++) {
      float fi = float(i);
      vec2 o = vec2(0.2 + 0.3 * fi, -0.1);
      float ang = 1.5708 + 0.5 * sin(t * (0.4 + fi * 0.13) + fi * 2.0);
      vec2 dir = vec2(cos(ang), sin(ang));
      vec2 v = uv - o;
      float along = dot(v, dir);
      float perp = abs(dir.x * v.y - dir.y * v.x);
      acc += vec3(0.15, 0.4, 1.0) * smoothstep(0.02 + along * 0.12, 0.0, perp) * step(0.0, along) * exp(-along * 1.2) * 0.5;
    }
    for (int i = 0; i < 18; i++) {
      float fi = float(i);
      float h = hash(vec2(fi, 7.7));
      float dep = hash(vec2(fi, 3.3));
      vec2 c2 = vec2(fract(h * 9.1 + sin(t * 0.2 + fi) * 0.04), fract(hash(vec2(fi, 1.9)) + t * 0.015 * (dep + 0.3)));
      float r = 0.03 + 0.09 * dep;
      float dd = length(uv - c2) / r;
      float disc = smoothstep(1.0, 0.85, dd) * (0.35 + 0.65 * smoothstep(0.6, 1.0, dd));
      vec3 bc = mix(vec3(0.15, 0.4, 1.0), vec3(0.6, 0.85, 1.0), hash(vec2(fi, 5.5)));
      acc += bc * disc * (0.18 + 0.25 * (1.0 - dep)) * (0.6 + 0.4 * sin(t * (1.0 + h * 2.0) + fi));
    }
    float wy = 0.10 + 0.06 * sin(uv.x * 3.14159);
    acc = mix(acc, vec3(0.35, 0.4, 0.5), smoothstep(0.004, 0.0, abs(uv.y - wy)));
    float bn = 12.0;
    float bi = floor(uv.x * bn);
    float bx = (bi + 0.5) / bn;
    vec2 bd = uv - vec2(bx, 0.10 + 0.06 * sin(bx * 3.14159) + 0.035);
    float on = 0.3 + 0.7 * step(0.5, fract(bi / 3.0 - t * 1.2));
    vec3 lc = mod(bi, 2.0) < 1.0 ? vec3(0.3, 0.6, 1.0) : vec3(0.85, 0.93, 1.0);
    acc += lc * on * (smoothstep(0.026, 0.018, length(bd)) * 1.3 + smoothstep(0.042, 0.0, length(bd)) * 0.5);
    col = acc;
  } else if (uEffect == 21) {
    // Gift wrap - navy satin, diamond emboss, 3D silver ribbon and knot, light sweep
    float wv = sin((uv.x + uv.y) * 8.0 * 6.2831);
    vec3 base = vec3(0.02, 0.1, 0.45) * (0.75 + 0.25 * wv) + vec3(0.1, 0.3, 0.9) * pow(max(wv, 0.0), 8.0) * 0.4;
    vec2 g = fract(uv * vec2(10.0, 7.0)) - 0.5;
    base += vec3(0.3, 0.55, 1.0) * smoothstep(0.08, 0.0, abs(abs(g.x) + abs(g.y) - 0.18)) * 0.25;
    float rx = (uv.x - 0.5) / 0.065;
    float ry = (uv.y - 0.5) / 0.065;
    float sx = sqrt(max(0.0, 1.0 - rx * rx));
    float sy = sqrt(max(0.0, 1.0 - ry * ry));
    vec3 silver = vec3(0.72, 0.8, 0.92);
    vec3 c2 = base;
    c2 = mix(c2, silver * (0.35 + 0.75 * sy) + vec3(1.0) * pow(sy, 20.0) * 0.6, step(abs(ry), 1.0));
    c2 = mix(c2, silver * (0.35 + 0.75 * sx) + vec3(1.0) * pow(sx, 20.0) * 0.6, step(abs(rx), 1.0) * (1.0 - step(abs(ry), 1.0)));
    vec2 kd = (uv - 0.5) / 0.09;
    float kr = dot(kd, kd);
    if (kr < 1.0) {
      vec3 kn = vec3(kd, sqrt(1.0 - kr));
      float df = max(dot(kn, normalize(vec3(-0.4, -0.6, 0.7))), 0.0);
      c2 = silver * (0.3 + 0.8 * df) + vec3(1.0) * pow(df, 30.0) * 0.8;
    }
    c2 += vec3(0.6, 0.8, 1.0) * smoothstep(0.06, 0.0, abs((uv.x - uv.y * 0.5) - (fract(t * 0.15) * 2.0 - 0.5))) * 0.35;
    col = c2;
  } else if (uEffect == 22) {
    // Countdown pulse: one shockwave per second, building up toward zero
    float k = clamp(t / max(uCount, 1.0), 0.0, 1.0);
    float f = fract(t);
    vec2 p = uv - 0.5;
    float r = length(p * vec2(1.0, 0.8));
    vec3 acc = navy(uv);
    float wave = f * 0.9;
    float ring = smoothstep(0.03, 0.0, abs(r - wave)) * (1.0 - f);
    float ring2 = smoothstep(0.09, 0.0, abs(r - wave)) * (1.0 - f) * 0.4;
    float flash = exp(-f * 6.0) * smoothstep(0.5, 0.0, r);
    vec3 blue = mix(vec3(0.1, 0.35, 1.0), vec3(0.75, 0.9, 1.0), k);
    acc += blue * (ring * 1.4 + ring2 + flash * (0.3 + 0.7 * k));
    float a = atan(p.y, p.x) / 6.2831 + 0.5;
    float seg = step(fract(a * 60.0), 0.6);
    float edgeR = smoothstep(0.47, 0.45, r) * smoothstep(0.42, 0.44, r);
    acc += vec3(0.3, 0.6, 1.0) * edgeR * seg * (0.12 + 0.88 * step(a, 1.0 - k));
    vec2 gp = uv * vec2(40.0, 24.0);
    float h = hash(floor(gp) + uSeed);
    float dotS = smoothstep(0.14, 0.0, length(fract(gp) - 0.5));
    acc += vec3(0.6, 0.8, 1.0) * dotS * pow(0.5 + 0.5 * sin(t * 6.0 + h * 6.28), 12.0) * step(1.0 - 0.25 * k, h);
    col = acc;
  } else if (uEffect == 23) {
    // Grand finale: opening mega burst, then a sky full of blue, white and gold fireworks
    vec3 acc = navy(uv) * 0.6;
    float endFade = smoothstep(15.0, 11.0, t);
    {
      vec2 d = uv - vec2(0.5, 0.42);
      d.y -= t * t * 0.01;
      float r = length(d);
      float a = atan(d.y, d.x);
      float rad = max(t * 0.45 * (1.0 - 0.18 * t), 0.001);
      float rays = pow(0.5 + 0.5 * cos(a * 28.0), 30.0);
      float fade = max(0.0, 1.0 - t / 3.0);
      acc += vec3(0.7, 0.88, 1.0) * (smoothstep(0.03, 0.0, abs(r - rad)) * (0.5 + rays * 3.0) + smoothstep(rad, rad * 0.3, r) * step(r, rad) * rays) * fade;
      acc += vec3(0.85, 0.92, 1.0) * exp(-t * 4.0) * smoothstep(0.6, 0.0, r) * 1.5;
    }
    for (int i = 0; i < 9; i++) {
      float fi = float(i);
      float period = 1.3 + fi * 0.17;
      float tt = t + fi * 0.37;
      float cyc = floor(tt / period);
      float lt = fract(tt / period) * period;
      vec2 seed = vec2(fi + 20.0 + uSeed * 7.31, cyc);
      float dep = 0.55 + 0.45 * hash(seed + 5.1);
      vec2 c0 = vec2(0.1 + 0.8 * hash(seed), 0.1 + 0.5 * hash(seed + 1.3));
      float k = hash(seed + 2.7);
      vec3 fc = k < 0.35 ? vec3(0.2, 0.5, 1.0) : (k < 0.65 ? vec3(0.5, 0.85, 1.0) : (k < 0.85 ? vec3(0.9, 0.95, 1.0) : vec3(1.0, 0.8, 0.4)));
      vec2 d = uv - c0;
      d.y -= lt * lt * 0.02;
      float r = length(d);
      float a = atan(d.y, d.x);
      float rad = max(lt * 0.32 * dep * (1.0 - 0.3 * lt), 0.001);
      float rays = pow(0.5 + 0.5 * cos(a * 22.0 + hash(seed) * 6.28), 24.0);
      float ring = smoothstep(0.025, 0.0, abs(r - rad)) + 0.4 * smoothstep(0.1, 0.0, abs(r - rad)) * step(r, rad);
      float trail = smoothstep(rad, rad * 0.4, r) * step(r, rad) * rays * 0.6;
      float fade = pow(max(0.0, 1.0 - lt / period * 1.05), 1.5);
      float tw = 0.55 + 0.45 * hash(floor(uv * 90.0) + floor(t * 14.0));
      float started = step(0.5 + fi * 0.18, t);
      acc += fc * (ring * (0.4 + rays * 3.0) + trail) * fade * tw * dep * started * endFade;
      acc += fc * smoothstep(0.1, 0.0, r) * smoothstep(0.3, 0.0, lt) * 0.7 * started * endFade;
    }
    vec2 gg = uv * vec2(90.0, 52.0);
    float glitter = step(0.988, hash(floor(gg) + floor(t * 18.0) + uSeed)) * smoothstep(0.3, 0.0, length(fract(gg) - 0.5));
    acc += vec3(0.85, 0.92, 1.0) * glitter * 0.9 * endFade;
    col = acc;
  } else if (uEffect == 24) {
    // Teddy bears floating
    vec3 acc = pastel(uv) * 0.95;
    for (int i = 0; i < 7; i++) {
      float fi = float(i);
      float h = hash(vec2(fi, 3.7));
      float dep = (fi + 1.0) / 7.0;
      float r = 0.06 + 0.06 * dep;
      vec2 c2 = vec2(fract(h + t * 0.015 * (dep + 0.3)) * 1.3 - 0.15, 0.15 + 0.7 * hash(vec2(fi, 9.2)) + 0.03 * sin(t * 1.2 + fi));
      float k = hash(vec2(fi, 1.4));
      vec3 fur = k < 0.5 ? vec3(0.8, 0.58, 0.38) : (k < 0.75 ? vec3(0.62, 0.76, 0.98) : vec3(0.98, 0.72, 0.8));
      vec4 b;
      b = ball(uv, c2 + vec2(-0.72, -0.72) * r, vec2(0.38 * r), fur * 0.9); acc = mix(acc, b.rgb, b.a);
      b = ball(uv, c2 + vec2(0.72, -0.72) * r, vec2(0.38 * r), fur * 0.9); acc = mix(acc, b.rgb, b.a);
      b = ball(uv, c2 + vec2(-0.72, -0.72) * r, vec2(0.2 * r), vec3(1.0, 0.85, 0.85)); acc = mix(acc, b.rgb, b.a);
      b = ball(uv, c2 + vec2(0.72, -0.72) * r, vec2(0.2 * r), vec3(1.0, 0.85, 0.85)); acc = mix(acc, b.rgb, b.a);
      b = ball(uv, c2, vec2(r), fur); acc = mix(acc, b.rgb, b.a);
      b = ball(uv, c2 + vec2(0.0, 0.3) * r, vec2(0.45 * r, 0.35 * r), vec3(1.0, 0.93, 0.85)); acc = mix(acc, b.rgb, b.a);
      b = ball(uv, c2 + vec2(0.0, 0.2) * r, vec2(0.13 * r, 0.1 * r), vec3(0.15, 0.1, 0.1)); acc = mix(acc, b.rgb, b.a);
      float blink = step(0.06, fract(t * 0.23 + h));
      b = ball(uv, c2 + vec2(-0.33, -0.12) * r, vec2(0.09 * r, 0.09 * r * blink + 0.01 * r), vec3(0.1)); acc = mix(acc, b.rgb, b.a);
      b = ball(uv, c2 + vec2(0.33, -0.12) * r, vec2(0.09 * r, 0.09 * r * blink + 0.01 * r), vec3(0.1)); acc = mix(acc, b.rgb, b.a);
      acc = mix(acc, vec3(1.0, 0.6, 0.65), smoothstep(0.12 * r, 0.0, length(uv - c2 - vec2(-0.55, 0.15) * r)) * 0.5);
      acc = mix(acc, vec3(1.0, 0.6, 0.65), smoothstep(0.12 * r, 0.0, length(uv - c2 - vec2(0.55, 0.15) * r)) * 0.5);
    }
    col = acc;
  } else if (uEffect == 25) {
    // Iridescent bubbles
    vec3 acc = mix(vec3(0.55, 0.74, 1.0), vec3(0.86, 0.92, 1.0), uv.y) * 0.9;
    for (int i = 0; i < 14; i++) {
      float fi = float(i);
      float h = hash(vec2(fi, 6.1));
      float dep = hash(vec2(fi, 2.9));
      float r = 0.035 + 0.07 * dep;
      vec2 c2 = vec2(fract(h * 7.3) + 0.04 * sin(t * 0.9 + fi * 1.7), 1.2 - fract(t * (0.04 + 0.06 * dep) + h) * 1.5);
      vec2 d = (uv - c2) / r;
      float rr = length(d);
      if (rr < 1.0) {
        float edge = smoothstep(0.7, 1.0, rr) * smoothstep(1.0, 0.96, rr);
        vec3 film = hsv(fract(rr * 1.5 + d.x * 0.3 + t * 0.1 + h), 0.45, 1.0);
        float hl = smoothstep(0.28, 0.0, length(d - vec2(-0.4, -0.45)));
        float hl2 = smoothstep(0.15, 0.0, length(d - vec2(0.45, 0.5)));
        acc = mix(acc, film, edge * 0.75) + film * 0.05 + vec3(1.0) * (hl * 0.8 + hl2 * 0.35);
      }
    }
    col = acc;
  } else if (uEffect == 26) {
    // Moon and stars nursery sky
    vec3 acc = mix(vec3(0.07, 0.09, 0.27), vec3(0.18, 0.22, 0.5), uv.y);
    vec2 gp = uv * vec2(26.0, 16.0);
    vec2 id = floor(gp);
    float h = hash(id);
    vec2 f = fract(gp) - 0.5 - (vec2(hash(id + 1.1), hash(id + 2.2)) - 0.5) * 0.5;
    float star = smoothstep(0.08, 0.0, length(f)) + (smoothstep(0.025, 0.0, abs(f.x)) * smoothstep(0.28, 0.0, abs(f.y)) + smoothstep(0.025, 0.0, abs(f.y)) * smoothstep(0.28, 0.0, abs(f.x))) * 0.6;
    acc += vec3(1.0, 0.95, 0.8) * star * step(0.62, h) * (0.4 + 0.6 * (0.5 + 0.5 * sin(t * 2.0 + h * 20.0)));
    vec2 mc = vec2(0.72, 0.3 + 0.01 * sin(t * 0.7));
    float m1 = length(uv - mc);
    float m2 = length(uv - mc - vec2(0.05, -0.04));
    acc += vec3(1.0, 0.93, 0.7) * 0.25 * smoothstep(0.38, 0.1, m1);
    acc = mix(acc, vec3(1.0, 0.95, 0.78) * (0.85 + 0.15 * smoothstep(0.14, 0.0, m1)), smoothstep(0.14, 0.135, m1) * smoothstep(0.125, 0.13, m2));
    float cl = fbm(vec2(uv.x * 3.0 - t * 0.05, uv.y * 6.0));
    acc = mix(acc, vec3(0.72, 0.76, 0.95), smoothstep(0.55, 0.75, cl) * smoothstep(0.55, 0.95, uv.y) * 0.8);
    col = acc;
  } else if (uEffect == 27) {
    // Fluffy clouds and a pastel rainbow
    vec3 acc = mix(vec3(0.55, 0.78, 1.0), vec3(0.86, 0.93, 1.0), uv.y);
    float rr = length((uv - vec2(0.5, 1.15)) * vec2(1.0, 1.2));
    float band = (rr - 0.62) / 0.28;
    if (band > 0.0 && band < 1.0) acc = mix(acc, hsv(band * 0.8, 0.38, 1.0), 0.8 * smoothstep(0.0, 0.08, band) * smoothstep(1.0, 0.92, band));
    for (int L = 0; L < 3; L++) {
      float fl = float(L);
      float y0 = 0.2 + 0.25 * fl;
      float c3 = fbm(vec2(uv.x * 4.0 - t * (0.03 + 0.02 * fl) + fl * 5.0, uv.y * 3.0));
      float mask = smoothstep(0.5, 0.58, c3 + 0.35 - abs(uv.y - y0) * 3.0);
      vec3 cloud = vec3(1.0) * (0.9 + 0.1 * c3) - vec3(0.08, 0.06, 0.0) * clamp((uv.y - y0) * 4.0, 0.0, 1.0);
      acc = mix(acc, cloud, mask);
    }
    col = acc;
  } else if (uEffect == 28) {
    // Bouncing soft toy blocks
    vec3 acc = pastel(uv);
    acc = mix(acc, vec3(0.97, 0.94, 0.9), smoothstep(0.86, 0.87, uv.y));
    for (int i = 0; i < 6; i++) {
      float fi = float(i);
      float h = hash(vec2(fi, 5.5));
      float s2 = 0.08 + 0.03 * hash(vec2(fi, 8.1));
      float x = 0.08 + 0.84 * fract(h * 5.1 + fi * 0.17);
      float bounce = abs(sin(t * (1.1 + h) + fi));
      acc *= 1.0 - 0.25 * smoothstep(1.0, 0.4, length((uv - vec2(x, 0.875)) / vec2(s2 * (1.0 - 0.4 * bounce) + 0.001, 0.018)));
    }
    for (int i = 0; i < 6; i++) {
      float fi = float(i);
      float h = hash(vec2(fi, 5.5));
      float s2 = 0.08 + 0.03 * hash(vec2(fi, 8.1));
      float x = 0.08 + 0.84 * fract(h * 5.1 + fi * 0.17);
      float bounce = abs(sin(t * (1.1 + h) + fi));
      vec2 p = (uv - vec2(x, 0.86 - s2 - bounce * 0.32)) / s2;
      float a = sin(t * (1.1 + h) + fi) * 0.25;
      p = mat2(cos(a), -sin(a), sin(a), cos(a)) * p;
      vec2 qd = abs(p) - vec2(0.75);
      float d = length(max(qd, 0.0)) + min(max(qd.x, qd.y), 0.0) - 0.25;
      if (d < 0.0) {
        float bev = smoothstep(0.0, -0.22, d);
        float rim = (1.0 - bev) * dot(normalize(p + 0.0001), vec2(-0.7, -0.7));
        vec3 base = hsv(fract(h * 3.7), 0.38, 1.0);
        vec3 cc = base * (0.82 + 0.18 * bev) + vec3(1.0) * max(rim, 0.0) * 0.45 - vec3(0.22) * max(-rim, 0.0);
        float emb = smoothstep(0.42, 0.38, length(p)) * smoothstep(0.26, 0.3, length(p));
        cc = mix(cc, base * 0.72, emb);
        acc = mix(acc, cc, smoothstep(0.0, -0.04, d));
      }
    }
    col = acc;
  } else if (uEffect == 29) {
    // Rubber ducks bobbing on water
    vec3 acc = mix(vec3(0.76, 0.88, 1.0), vec3(0.96, 0.97, 1.0), uv.y * 0.6);
    float water = 0.62 + 0.015 * sin(uv.x * 14.0 + t * 2.0) + 0.01 * sin(uv.x * 31.0 - t * 3.0);
    for (int i = 0; i < 4; i++) {
      float fi = float(i);
      float h = hash(vec2(fi, 4.4));
      float s2 = 0.1 + 0.03 * hash(vec2(fi, 7.7));
      float x = fract(h + t * 0.025 * (0.6 + h)) * 1.3 - 0.15;
      float wl = 0.62 + 0.015 * sin(x * 14.0 + t * 2.0) + 0.01 * sin(x * 31.0 - t * 3.0);
      vec2 c2 = vec2(x, wl - s2 * 0.3);
      vec3 yel = vec3(1.0, 0.84, 0.2);
      vec4 b;
      b = ball(uv, c2, vec2(s2, 0.6 * s2), yel); acc = mix(acc, b.rgb, b.a);
      b = ball(uv, c2 + vec2(-0.75, -0.25) * s2, vec2(0.3 * s2, 0.22 * s2), yel); acc = mix(acc, b.rgb, b.a);
      vec2 hc = c2 + vec2(0.45, -0.7) * s2;
      b = ball(uv, hc, vec2(0.42 * s2), yel); acc = mix(acc, b.rgb, b.a);
      b = ball(uv, hc + vec2(0.42, 0.06) * s2, vec2(0.24 * s2, 0.1 * s2), vec3(1.0, 0.5, 0.15)); acc = mix(acc, b.rgb, b.a);
      b = ball(uv, hc + vec2(0.13, -0.1) * s2, vec2(0.07 * s2), vec3(0.08)); acc = mix(acc, b.rgb, b.a);
      b = ball(uv, c2 + vec2(-0.05, -0.1) * s2, vec2(0.42 * s2, 0.25 * s2), yel * 0.92); acc = mix(acc, b.rgb, b.a * 0.8);
    }
    if (uv.y > water) {
      vec3 wc = mix(vec3(0.42, 0.7, 0.98), vec3(0.22, 0.46, 0.86), clamp((uv.y - water) * 2.2, 0.0, 1.0));
      wc += vec3(1.0) * 0.25 * smoothstep(0.012, 0.0, abs(uv.y - water - 0.008));
      wc += vec3(0.9, 0.95, 1.0) * 0.12 * smoothstep(0.6, 1.0, sin(uv.x * 40.0 + uv.y * 90.0 - t * 2.0));
      acc = wc;
    }
    col = acc;
  } else if (uEffect == 30) {
    // Silk ribbons: twisting satin bands, blue and white, front/back faces, moving sheen, soft shadows
    vec3 acc = navy(uv);
    for (int i = 0; i < 6; i++) {
      float fi = float(i);
      float dep = (fi + 1.0) / 6.0;
      float h = hash(vec2(fi, 12.3));
      float sp = 0.6 + 0.5 * h;
      float fq = 3.0 + 2.0 * h;
      float base = 0.12 + 0.76 * fract(h * 7.1 + fi * 0.23);
      float a1 = uv.x * fq + t * sp + fi * 1.7;
      float a2 = uv.x * 9.0 - t * sp * 1.3 + fi;
      float cy = base + 0.09 * sin(a1) + 0.035 * sin(a2);
      float dy = 0.09 * fq * cos(a1) + 0.315 * cos(a2);
      float th = uv.x * (4.0 + 3.0 * h) - t * (1.2 + h) + fi * 2.0;
      float cs = cos(th);
      float w = (0.028 + 0.034 * dep) * (0.12 + 0.88 * abs(cs)) * sqrt(1.0 + dy * dy);
      acc *= 1.0 - 0.35 * dep * smoothstep(1.7, 0.5, abs((uv.y - cy - 0.025) / (w + 0.001)));
      float v = (uv.y - cy) / w;
      if (abs(v) < 1.0) {
        bool white = mod(fi, 2.0) > 0.5;
        vec3 front = white ? vec3(0.92, 0.95, 1.0) : vec3(0.08, 0.34, 1.0);
        vec3 back = white ? vec3(0.62, 0.7, 0.84) : vec3(0.03, 0.15, 0.58);
        float curve = sqrt(1.0 - v * v);
        float sheen = pow(max(0.0, 1.0 - abs(v - sin(th) * 0.6) * 1.8), 6.0);
        vec3 rc = (cs > 0.0 ? front : back) * (0.45 + 0.55 * curve) * (0.35 + 0.65 * abs(cs))
                + vec3(1.0) * sheen * (0.3 + 0.55 * abs(cs));
        acc = mix(acc, rc * (0.6 + 0.4 * dep), smoothstep(1.0, 0.82, abs(v)));
      }
    }
    col = acc;
  } else if (uEffect == 31) {
    // Curly streamers: spiral party ribbons tumbling down
    vec3 acc = navy(uv);
    for (int i = 0; i < 8; i++) {
      float fi = float(i);
      float h = hash(vec2(fi, 21.7));
      float dep = 0.4 + 0.6 * hash(vec2(fi, 3.9));
      float x0 = 0.07 + 0.86 * fract(h * 5.3 + fi * 0.31);
      float R = 0.025 + 0.03 * dep;
      float k = 16.0 + 10.0 * h;
      float head = fract(t * (0.07 + 0.05 * dep) + h) * 1.8 - 0.3;
      float len = 0.5 + 0.2 * h;
      if (uv.y < head && uv.y > head - len) {
        float ph = uv.y * k + t * (1.5 + h) + fi;
        float xc = x0 + R * sin(ph) + 0.02 * sin(uv.y * 3.0 + t + fi);
        float dxdy = R * k * cos(ph);
        float tw = cos(ph * 0.5 + t * 2.0 + fi);
        float w = (0.013 + 0.014 * dep) * (0.2 + 0.8 * abs(tw)) * sqrt(1.0 + dxdy * dxdy);
        float v = (uv.x - xc) / w;
        if (abs(v) < 1.0) {
          float cs = cos(ph);
          bool white = mod(fi, 2.0) > 0.5;
          vec3 front = white ? vec3(0.92, 0.95, 1.0) : vec3(0.1, 0.38, 1.0);
          vec3 back = white ? vec3(0.6, 0.68, 0.82) : vec3(0.03, 0.14, 0.55);
          float side = smoothstep(-0.35, 0.35, tw);
          float sheen = pow(max(0.0, 1.0 - abs(v - sin(ph) * 0.5) * 1.8), 6.0);
          vec3 rc = mix(back, front, side) * (0.45 + 0.55 * sqrt(1.0 - v * v)) * (0.45 + 0.55 * abs(tw))
                  + vec3(1.0) * sheen * (0.25 + 0.5 * abs(tw)) + vec3(1.0) * pow(max(cs, 0.0), 10.0) * 0.3;
          float fade = smoothstep(head - len, head - len + 0.1, uv.y) * smoothstep(head, head - 0.02, uv.y);
          acc = mix(acc, rc * (0.55 + 0.45 * dep), smoothstep(1.0, 0.78, abs(v)) * fade);
        }
      }
    }
    col = acc;
  } else if (uEffect == 32) {
    // Ramadan lanterns: hanging fanous, swaying and glowing under the stars
    vec3 acc = mix(vec3(0.01, 0.02, 0.08), vec3(0.04, 0.05, 0.18), uv.y);
    vec2 sg = uv * vec2(30.0, 18.0);
    float sh = hash(floor(sg));
    acc += vec3(1.0, 0.9, 0.7) * smoothstep(0.08, 0.0, length(fract(sg) - 0.5)) * step(0.86, sh) * (0.5 + 0.5 * sin(t * 2.0 + sh * 30.0));
    for (int i = 0; i < 5; i++) {
      float fi = float(i);
      float h = hash(vec2(fi, 31.7));
      float x0 = 0.1 + 0.2 * fi;
      float len = 0.12 + 0.25 * h;
      float sw = 0.07 * sin(t * (0.8 + 0.3 * h) + fi * 1.3);
      vec2 dir = vec2(sin(sw), cos(sw));
      vec2 rel = uv - vec2(x0, 0.0);
      float along = dot(rel, dir);
      float perp = abs(rel.x * dir.y - rel.y * dir.x);
      acc = mix(acc, vec3(0.6, 0.48, 0.25), smoothstep(0.003, 0.0, perp) * step(0.0, along) * step(along, len));
      float sz = 0.07 + 0.02 * h;
      vec2 lp = uv - (vec2(x0, 0.0) + dir * (len + sz * 1.35));
      lp = vec2(lp.x * cos(sw) - lp.y * sin(sw), lp.x * sin(sw) + lp.y * cos(sw));
      vec2 q = lp / sz;
      float bw = 0.55 * (1.0 - 0.35 * abs(q.y));
      float body = step(abs(q.y), 1.0) * smoothstep(bw, bw - 0.05, abs(q.x));
      float cap = step(-1.35, q.y) * step(q.y, -1.0) * smoothstep(0.32, 0.28, abs(q.x));
      float base = step(1.0, q.y) * step(q.y, 1.2) * smoothstep(0.38, 0.34, abs(q.x));
      float flick = 0.85 + 0.15 * sin(t * 9.0 + fi * 3.0) + 0.05 * sin(t * 23.0 + fi);
      float pat = 0.5 + 0.5 * cos(q.x * 18.0) * cos(q.y * 9.0);
      vec3 glass = mix(vec3(1.0, 0.62, 0.18), vec3(1.0, 0.92, 0.62), pat) * flick;
      vec3 frame = vec3(0.78, 0.58, 0.22);
      vec3 lc = mix(glass, frame * 0.7, smoothstep(0.82, 1.0, abs(q.x) / max(bw, 0.01)));
      acc += vec3(1.0, 0.6, 0.2) * exp(-length(lp) / sz * 1.1) * 0.35 * flick;
      acc = mix(acc, lc, body);
      acc = mix(acc, frame, max(cap, base));
    }
    col = acc;
  } else if (uEffect == 33) {
    // Islamic geometric pattern: gold 8-point stars with a moving shimmer
    vec2 p = uv * vec2(6.0, 4.0);
    vec2 g = fract(p) - 0.5;
    float s1 = max(abs(g.x), abs(g.y));
    vec2 r = vec2(g.x + g.y, g.x - g.y) * 0.7071;
    float s2 = max(abs(r.x), abs(r.y));
    float star = min(s1, s2);
    float line = smoothstep(0.02, 0.0, abs(star - 0.3)) + smoothstep(0.015, 0.0, abs(max(s1, s2) - 0.42)) * 0.7;
    line += (smoothstep(0.012, 0.0, abs(abs(g.x) - 0.5)) + smoothstep(0.012, 0.0, abs(abs(g.y) - 0.5))) * 0.3;
    float shimmer = 0.5 + 0.5 * sin((uv.x + uv.y) * 6.0 - t * 1.5);
    vec3 bg = mix(vec3(0.02, 0.05, 0.16), vec3(0.03, 0.1, 0.25), uv.y);
    vec3 acc = bg + vec3(1.0, 0.78, 0.35) * (0.6 + 0.6 * shimmer) * clamp(line, 0.0, 1.0);
    acc += vec3(0.1, 0.2, 0.45) * smoothstep(0.3, 0.0, star) * 0.5 * (0.5 + 0.5 * sin(t + hash(floor(p)) * 6.0));
    col = acc;
  } else if (uEffect == 34) {
    // Qatar flag: maroon with the white serrated band (9 points), waving in 3D
    float ph = uv.x * 7.0 - t * 2.5;
    float amp = 0.3 + uv.x;
    vec2 q = vec2(uv.x, uv.y + sin(ph) * 0.025 * amp);
    float tri = abs(fract(q.y * 9.0) - 0.5) * 2.0;
    float edge = 0.28 + 0.07 * (1.0 - tri);
    vec3 maroon = vec3(0.54, 0.08, 0.22);
    vec3 acc = mix(vec3(0.96), maroon, smoothstep(edge - 0.003, edge + 0.003, q.x));
    acc *= 0.82 + 0.25 * cos(ph) * amp;
    acc += vec3(1.0) * pow(max(0.0, cos(ph - 0.6)), 12.0) * 0.12;
    col = acc;
  } else if (uEffect == 35) {
    // Golden hearts floating up
    vec3 acc = mix(vec3(0.08, 0.03, 0.06), vec3(0.18, 0.06, 0.12), uv.y);
    for (int i = 0; i < 9; i++) {
      float fi = float(i);
      float h = hash(vec2(fi, 41.3));
      float dep = 0.4 + 0.6 * hash(vec2(fi, 2.6));
      float r = 0.04 + 0.05 * dep;
      vec2 c2 = vec2(fract(h * 6.7) + 0.03 * sin(t * 1.1 + fi), 1.2 - fract(t * (0.04 + 0.05 * dep) + h) * 1.5);
      vec2 q = (uv - c2) * vec2(uAspect > 0.0 ? uAspect : 1.0, 1.0) / r;
      float an = 0.3 * sin(t + fi);
      q = vec2(q.x * cos(an) - q.y * sin(an), q.x * sin(an) + q.y * cos(an));
      vec2 hp = vec2(q.x, -q.y + 0.15) * 1.25;
      float a = dot(hp, hp) - 1.0;
      float v = a * a * a - hp.x * hp.x * hp.y * hp.y * hp.y;
      if (v < 0.0) {
        float k = hash(vec2(fi, 7.4));
        vec3 base = k < 0.5 ? vec3(1.0, 0.75, 0.3) : (k < 0.8 ? vec3(0.95, 0.45, 0.55) : vec3(0.95, 0.92, 0.88));
        float body = clamp(-v * 2.5, 0.0, 1.0);
        float hl = smoothstep(0.45, 0.0, length(hp - vec2(-0.45, 0.45)));
        acc = mix(acc, base * (0.45 + 0.6 * body) * (0.6 + 0.4 * dep) + vec3(1.0) * hl * 0.6, smoothstep(0.0, 0.02, -v));
      }
    }
    col = acc;
  } else if (uEffect == 36) {
    // Gold sparkle shower with soft bokeh
    vec3 acc = vec3(0.02, 0.015, 0.03);
    for (int L = 0; L < 3; L++) {
      float fl = float(L);
      vec2 gp = uv * vec2(28.0 - fl * 7.0, 16.0 - fl * 4.0);
      gp.y -= t * (0.6 + fl * 0.5);
      vec2 id = floor(gp);
      vec2 f = fract(gp) - 0.5;
      float h = hash(id + fl * 9.0);
      f -= (vec2(hash(id + 1.7), hash(id + 3.1)) - 0.5) * 0.6;
      float tw = pow(0.5 + 0.5 * sin(t * 5.0 + h * 40.0), 6.0);
      float sp = smoothstep(0.1, 0.0, length(f)) + (smoothstep(0.02, 0.0, abs(f.x)) * smoothstep(0.3, 0.0, abs(f.y)) + smoothstep(0.02, 0.0, abs(f.y)) * smoothstep(0.3, 0.0, abs(f.x))) * tw;
      acc += mix(vec3(1.0, 0.75, 0.3), vec3(1.0, 0.95, 0.8), h) * sp * step(0.55, h) * (0.4 + 0.3 * fl);
    }
    for (int i = 0; i < 8; i++) {
      float fi = float(i);
      vec2 c2 = vec2(hash(vec2(fi, 1.1)), fract(hash(vec2(fi, 2.2)) + t * 0.02));
      float dd = length(uv - c2) / (0.06 + 0.06 * hash(vec2(fi, 3.3)));
      acc += vec3(1.0, 0.7, 0.3) * smoothstep(1.0, 0.8, dd) * 0.08;
    }
    col = acc;
  } else if (uEffect == 37) {
    // Graduation cap toss
    vec3 acc = mix(vec3(0.02, 0.04, 0.12), vec3(0.05, 0.1, 0.28), uv.y);
    for (int i = 0; i < 8; i++) {
      float fi = float(i);
      float h = hash(vec2(fi, 51.9));
      float tt = fract(t * (0.18 + 0.08 * h) + h);
      vec2 c2 = vec2(0.08 + 0.84 * fract(h * 3.3 + fi * 0.21) + (tt - 0.5) * 0.15 * (h - 0.5), 1.2 - sin(tt * 3.14159) * (0.85 + 0.2 * h));
      float s2 = 0.085 + 0.04 * hash(vec2(fi, 9.9));
      vec2 q = (uv - c2) * vec2(uAspect > 0.0 ? uAspect : 1.0, 1.0) / s2;
      float a = t * (2.0 + 3.0 * h) + fi;
      q = vec2(q.x * cos(a) - q.y * sin(a), q.x * sin(a) + q.y * cos(a));
      float tilt = 1.6 + 1.2 * abs(sin(t * 2.0 + fi));
      float board = abs(q.x) + abs(q.y) * tilt;
      vec2 bq = q - vec2(0.0, 0.35);
      acc = mix(acc, vec3(0.03, 0.04, 0.08), step(abs(bq.x), 0.45) * step(abs(bq.y), 0.22));
      float bm = smoothstep(1.0, 0.95, board);
      vec3 bc = vec3(0.08, 0.1, 0.2) + vec3(0.9, 0.7, 0.3) * smoothstep(0.86, 0.98, board) + vec3(0.18, 0.22, 0.35) * (0.6 - q.y * 0.3);
      acc = mix(acc, bc, bm);
      float tas = smoothstep(0.06, 0.0, abs(q.y)) * step(0.0, q.x) * step(q.x, 0.9) * bm;
      float drop = smoothstep(0.07, 0.0, abs(q.x - 0.9)) * step(0.0, q.y) * step(q.y, 0.6);
      acc = mix(acc, vec3(1.0, 0.8, 0.25), max(tas, drop));
    }
    col = acc;
  } else if (uEffect == 38) {
    // Edge trace: light runs around the surface edges and across an inner grid
    float dt0 = uv.y; float dr = 1.0 - uv.x; float db = 1.0 - uv.y; float dl = uv.x;
    float per;
    if (dt0 <= dr && dt0 <= db && dt0 <= dl) per = uv.x;
    else if (dr <= db && dr <= dl) per = 1.0 + uv.y;
    else if (db <= dl) per = 3.0 - uv.x;
    else per = 4.0 - uv.y;
    vec2 e = min(uv, 1.0 - uv);
    float border = smoothstep(0.028, 0.0, min(e.x, e.y));
    float runner = 0.0;
    for (int i = 0; i < 3; i++) {
      float pos = fract(t * 0.25 + float(i) / 3.0) * 4.0;
      float d = abs(per - pos);
      d = min(d, 4.0 - d);
      runner += exp(-d * 6.0);
    }
    vec2 g = abs(fract(uv * 3.0) - 0.5);
    float grid = smoothstep(0.488, 0.5, max(g.x, g.y));
    float sweepX = exp(-abs(uv.x - fract(t * 0.3)) * 30.0);
    float sweepY = exp(-abs(uv.y - fract(t * 0.21 + 0.5)) * 30.0);
    col = c * border * (0.45 + 2.2 * runner) + vec3(1.0) * border * runner * 0.5
        + c * grid * (0.18 + 1.4 * max(sweepX * step(0.47, g.x), sweepY * step(0.47, g.y)));
  } else if (uEffect == 39) {
    // Tile flip: the surface breaks into tiles that flip over in a wave
    vec2 gp = uv * vec2(8.0, 5.0);
    vec2 id = floor(gp);
    vec2 f = fract(gp) - 0.5;
    float delay = (id.x + id.y) * 0.12 + hash(id) * 0.2;
    float pp = mod(t * 0.6, 4.0) - delay;
    float ph = (smoothstep(0.0, 0.7, pp) + smoothstep(2.0, 2.7, pp)) * 3.14159;
    float k = cos(ph);
    float w = abs(k) * 0.46;
    float tile = smoothstep(w, w - 0.02, abs(f.x)) * smoothstep(0.46, 0.44, abs(f.y));
    vec3 front = c;
    vec3 back = vec3(0.85, 0.92, 1.0);
    vec3 tc = (k > 0.0 ? front : back) * (0.45 + 0.55 * abs(k)) * (0.8 + 0.2 * hash(id)) + vec3(1.0) * pow(abs(k), 30.0) * 0.15 * smoothstep(0.1, -0.3, f.y);
    col = tc * tile;
  } else if (uEffect == 40) {
    // Depth tunnel: the surface opens into a 3D tunnel
    vec2 p = (uv - 0.5) * vec2(1.6, 1.0);
    float r = max(abs(p.x), abs(p.y));
    float z = 0.25 / max(r, 0.001) + t * 0.6;
    float a = atan(p.y, p.x);
    float rings = smoothstep(0.007, 0.0, (0.5 - abs(fract(z) - 0.5)) * 4.0 * r * r);
    float lanes = smoothstep(0.47, 0.5, abs(fract(a / 6.2831 * 8.0) - 0.5));
    float fog = smoothstep(0.02, 0.5, r);
    col = (c * rings * 1.2 + c * 0.35 * lanes) * fog + vec3(0.01, 0.02, 0.05) + c * 0.25 * smoothstep(0.12, 0.0, r);
  }
  gl_FragColor = vec4(col, uOpacity * shapeMask(uv));
}
"""

    const val IMAGE_FS = PRECISION + MASK + """
varying vec3 vTex;
uniform sampler2D uTex;
uniform float uOpacity;
uniform vec3 uKB;
void main() {
  vec2 uv = vTex.xy / vTex.z;
  vec4 c = texture2D(uTex, (uv - 0.5) * (1.0 - uKB.x) + 0.5 + uKB.yz);
  gl_FragColor = vec4(c.rgb, c.a * uOpacity * shapeMask(uv));
}
"""

    /** Text (alpha mask) with a glow. uEffect 0 = chosen color, 1 = rainbow. */
    /** Text (alpha mask). uEffect 0 = chosen color with glow, 1 = 3D blue chrome with depth. */
    const val TEXT_FS = PRECISION + MASK + """
varying vec3 vTex;
uniform sampler2D uTex;
uniform float uTime;
uniform vec3 uColor;
uniform float uOpacity;
uniform int uEffect;
uniform float uZoom;
uniform float uFade;
void main() {
  float M = shapeMask(vTex.xy / vTex.z);
  vec2 uv = (vTex.xy / vTex.z - 0.5) * uZoom + 0.5;
  if (uEffect == 2) uv.y += 0.012 * sin(uv.x * 9.0 + uTime * 2.5);
  float a = texture2D(uTex, uv).a;
  float g = 0.0;
  for (int i = 0; i < 8; i++) {
    float an = float(i) * 0.7854;
    g += texture2D(uTex, uv + vec2(cos(an) * 0.008, sin(an) * 0.02)).a;
  }
  g /= 8.0;
  if (uEffect == 3) {
    // 3D ribbon banner: waving satin band with the text printed on it, folded notched tails
    vec2 q = vTex.xy / vTex.z;
    float ph = q.x * 5.65 - uTime * 1.6;
    float cy = 0.5 + 0.07 * sin(ph);
    float slope = 0.4 * cos(ph);
    float light = clamp(0.78 - slope * 0.55, 0.3, 1.2);
    float v = (q.y - cy) / 0.3;
    vec3 c = vec3(0.0);
    float cov = 0.0;
    // soft shadow under the ribbon
    float shv = (q.y - cy - 0.06) / 0.34;
    float shadow = smoothstep(1.0, 0.5, abs(shv)) * smoothstep(0.0, 0.08, q.x) * smoothstep(1.0, 0.92, q.x) * 0.35;
    // tails behind, lower, with V notches
    float v2 = (q.y - cy - 0.12) / 0.24;
    float notchL = 0.07 * (1.0 - abs(v2));
    float inTail = smoothstep(1.0, 0.95, abs(v2)) *
      max(smoothstep(notchL, notchL + 0.004, q.x) * smoothstep(0.17, 0.12, q.x), smoothstep(0.83, 0.88, q.x) * smoothstep(1.0 - notchL, 0.996 - notchL, q.x));
    vec3 tailC = vec3(0.03, 0.13, 0.48) * light * (1.0 - v2 * v2 * 0.3);
    c = mix(c, tailC, inTail);
    cov = max(cov, inTail);
    // main band
    float bodyA = smoothstep(1.0, 0.96, abs(v)) * smoothstep(0.075, 0.085, q.x) * smoothstep(0.925, 0.915, q.x);
    vec2 tuv = (vec2((q.x - 0.1) / 0.8, v * 0.5 + 0.5) - 0.5) * uZoom + 0.5;
    float inT = step(0.0, tuv.x) * step(tuv.x, 1.0);
    float ta = texture2D(uTex, tuv).a * inT;
    float tsh = texture2D(uTex, tuv + vec2(-0.003, -0.02)).a * inT;
    float sheen = pow(max(0.0, 1.0 - abs(v + 0.45 - 0.3 * sin(ph + 1.0)) * 2.0), 8.0);
    vec3 rib = vec3(0.07, 0.3, 0.95) * light * (1.0 - v * v * 0.35) + vec3(1.0) * sheen * 0.35 * light;
    float stripe = smoothstep(0.84, 0.87, abs(v)) * smoothstep(0.95, 0.92, abs(v));
    rib = mix(rib, vec3(0.88, 0.93, 1.0) * light, stripe);
    float endFold = smoothstep(0.12, 0.08, q.x) + smoothstep(0.88, 0.92, q.x);
    rib *= 1.0 - 0.35 * endFold;
    vec3 bc = mix(rib, rib * 0.5, tsh * (1.0 - ta) * 0.8);
    bc = mix(bc, vec3(1.0) * (0.82 + 0.18 * light) + vec3(1.0) * sheen * 0.1, ta);
    c = mix(c, bc, bodyA);
    cov = max(cov, bodyA);
    gl_FragColor = vec4(c, max(cov, shadow) * uOpacity * uFade * M);
  } else if (uEffect == 2) {
    float o1 = 0.0;
    float o2 = 0.0;
    float sh = 0.0;
    for (int i = 0; i < 16; i++) {
      float an = float(i) * 0.3927;
      vec2 dir = vec2(cos(an), sin(an) * 2.6);
      o1 += texture2D(uTex, uv + dir * 0.005).a;
      o2 += texture2D(uTex, uv + dir * 0.011).a;
      sh += texture2D(uTex, uv - vec2(0.006, 0.02) + dir * 0.012).a;
    }
    o1 /= 16.0; o2 /= 16.0; sh /= 16.0;
    float outl = smoothstep(0.05, 0.3, o1 * 0.65 + o2 * 0.35);
    vec3 face = mix(vec3(0.3, 0.55, 1.0), vec3(1.0, 0.42, 0.68), smoothstep(0.15, 0.85, uv.y + 0.12 * sin(uv.x * 6.0 + uTime)));
    face += vec3(1.0) * 0.18 * smoothstep(0.02, 0.0, abs(fract(uv.x * 0.7 - uTime * 0.15) - 0.5) - 0.02);
    vec3 col = mix(vec3(1.0), face, a);
    float body = max(a, outl);
    vec3 outc = mix(vec3(0.25, 0.28, 0.55), col, body);
    gl_FragColor = vec4(outc, max(body, smoothstep(0.0, 0.5, sh) * 0.55) * uOpacity * uFade * M);
  } else if (uEffect == 1) {
    float ext = 0.0;
    for (int i = 1; i < 10; i++) {
      float fi = float(i);
      ext = max(ext, texture2D(uTex, uv - vec2(0.0008, 0.0028) * fi).a * (1.0 - fi * 0.05));
    }
    float ax = texture2D(uTex, uv + vec2(0.002, 0.0)).a - texture2D(uTex, uv - vec2(0.002, 0.0)).a;
    float ay = texture2D(uTex, uv + vec2(0.0, 0.006)).a - texture2D(uTex, uv - vec2(0.0, 0.006)).a;
    vec3 n = normalize(vec3(-ax * 1.6, -ay * 1.6, 1.0));
    float dif = max(dot(n, normalize(vec3(-0.5, -0.7, 0.6))), 0.0);
    float band = 0.5 + 0.5 * sin(uv.y * 18.0);
    vec3 face = mix(vec3(0.92, 0.97, 1.0), vec3(0.3, 0.6, 1.0), band * 0.75);
    face *= 0.7 + 0.5 * dif;
    face += vec3(1.0) * smoothstep(0.05, 0.0, abs(uv.x + uv.y * 0.4 - fract(uTime * 0.18) * 2.2 + 0.3)) * 0.6;
    vec3 side = mix(vec3(0.02, 0.1, 0.45), vec3(0.1, 0.35, 1.0), ext);
    float body = max(a, ext * 0.97);
    vec3 col = mix(side, face, a);
    float glow = g * (0.5 + 0.2 * sin(uTime * 2.0));
    vec3 outc = mix(vec3(0.15, 0.45, 1.0), col, body);
    gl_FragColor = vec4(outc, max(body, glow) * uOpacity * uFade * M);
  } else {
    vec3 col = mix(uColor * (1.05 + 0.15 * sin(uTime * 3.0)), vec3(1.0), 0.18 * a);
    float glow = g * (0.55 + 0.25 * sin(uTime * 2.0));
    gl_FragColor = vec4(col * (a + (1.0 - a) * 0.8), max(a, glow) * uOpacity * uFade * M);
  }
}
"""

    const val VIDEO_FS = """#extension GL_OES_EGL_image_external : require
precision mediump float;
""" + MASK + """
varying vec3 vTex;
uniform samplerExternalOES uTex;
uniform mat4 uSt;
uniform float uOpacity;
void main() {
  vec2 uv = vTex.xy / vTex.z;
  vec2 tc = (uSt * vec4(uv.x, 1.0 - uv.y, 0.0, 1.0)).xy;
  gl_FragColor = vec4(texture2D(uTex, tc).rgb, uOpacity * shapeMask(uv));
}
"""

    const val LINE_VS = """
attribute vec2 aPos;
void main() { gl_Position = vec4(aPos, 0.0, 1.0); }
"""

    const val LINE_FS = """
precision mediump float;
uniform vec4 uCol;
void main() { gl_FragColor = uCol; }
"""
}
