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

    const val EFFECT_FS = PRECISION + """
varying vec3 vTex;
uniform float uTime;
uniform vec3 uColor;
uniform float uOpacity;
uniform int uEffect;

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
    // Confetti
    vec3 acc = vec3(0.02);
    for (int L = 0; L < 3; L++) {
      float fl = float(L);
      float sc = 9.0 + fl * 6.0;
      vec2 p = uv * vec2(sc, sc * 0.6);
      p.y -= t * (0.8 + fl * 0.35);
      vec2 id = floor(p);
      vec2 f = fract(p) - 0.5;
      float h = hash(id + fl * 17.0);
      if (h > 0.5) {
        float a = t * (h - 0.5) * 12.0 + h * 20.0;
        vec2 q = f - vec2(sin(t * 2.0 + h * 30.0) * 0.25, (hash(id + 3.1) - 0.5) * 0.4);
        q = mat2(cos(a), -sin(a), sin(a), cos(a)) * q;
        q.y *= 1.0 + 0.8 * sin(t * 5.0 + h * 40.0);
        float r = step(abs(q.x), 0.17) * step(abs(q.y), 0.07);
        acc = mix(acc, hsv(fract(h * 7.0), 0.85, 1.0), r);
      }
    }
    col = acc;
  } else if (uEffect == 17) {
    // Balloons
    vec3 acc = mix(vec3(0.03, 0.01, 0.06), vec3(0.10, 0.02, 0.14), uv.y);
    for (int i = 0; i < 10; i++) {
      float fi = float(i);
      float h = hash(vec2(fi, 4.2));
      float sp = 0.10 + 0.08 * hash(vec2(fi, 8.8));
      float y = 1.3 - fract(t * sp + h) * 1.7;
      float x = 0.08 + 0.84 * fract(h * 13.7 + fi * 0.37) + 0.03 * sin(t * 1.3 + fi);
      vec2 d = (uv - vec2(x, y)) * vec2(1.0, 0.8);
      float r = 0.08;
      float sy = uv.y - (y + r / 0.8);
      float str = step(0.0, sy) * step(sy, 0.2) * smoothstep(0.004, 0.0, abs(uv.x - x - 0.012 * sin(sy * 40.0 + t * 3.0)));
      acc = mix(acc, vec3(0.85), str * 0.6);
      float body = smoothstep(r, r - 0.008, length(d));
      float shine = smoothstep(0.025, 0.0, length(d - vec2(-0.028, -0.03)));
      vec3 bc = hsv(fract(h * 5.3), 0.8, 1.0) * (0.7 + 0.3 * (1.0 - length(d) / r));
      acc = mix(acc, bc + shine * 0.6, body);
    }
    col = acc;
  } else if (uEffect == 18) {
    // Fireworks
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 5; i++) {
      float fi = float(i);
      float period = 2.2 + fi * 0.37;
      float tt = t + fi * 1.3;
      float cyc = floor(tt / period);
      float lt = fract(tt / period) * period;
      vec2 seed = vec2(fi, cyc);
      vec2 c0 = vec2(0.15 + 0.7 * hash(seed), 0.15 + 0.45 * hash(seed + 1.3));
      vec3 fc = hsv(hash(seed + 2.7), 0.75, 1.0);
      vec2 d = uv - c0;
      float r = length(d);
      float a = atan(d.y, d.x);
      float rad = lt * 0.28 * (1.0 - 0.22 * lt);
      float rays = pow(0.5 + 0.5 * cos(a * 16.0 + hash(seed) * 6.28), 18.0);
      float ring = smoothstep(0.03, 0.0, abs(r - rad)) + 0.35 * smoothstep(0.09, 0.0, abs(r - rad)) * step(r, rad);
      float fade = max(0.0, 1.0 - lt / period * 1.1);
      float sp = 0.6 + 0.4 * hash(floor(uv * 80.0) + floor(t * 12.0));
      acc += fc * ring * (0.5 + rays * 2.6) * fade * sp;
      acc += fc * smoothstep(rad, 0.0, r) * 0.12 * fade * fade;
    }
    col = acc;
  } else if (uEffect == 19) {
    // Candles
    vec3 acc = vec3(0.02, 0.01, 0.0);
    float n = 5.0;
    float idx = floor(uv.x * n);
    float lx = (uv.x - (idx + 0.5) / n) * n;
    float bodyM = step(abs(lx), 0.12) * step(0.58, uv.y);
    vec3 bc = hsv(fract(idx * 0.21 + 0.55), 0.45, 0.95);
    float stripe = step(0.5, fract(uv.y * 12.0 + lx * 3.0));
    acc = mix(acc, mix(bc, vec3(1.0), stripe * 0.5), bodyM);
    acc = mix(acc, vec3(0.1), step(abs(lx), 0.015) * step(0.53, uv.y) * step(uv.y, 0.58));
    float fl = 0.85 + 0.15 * sin(t * 13.0 + idx * 2.1) + 0.08 * sin(t * 29.0 + idx);
    vec2 fp = vec2(lx + 0.04 * sin(t * 7.0 + idx * 3.0) * clamp((0.53 - uv.y) * 8.0, 0.0, 1.0), uv.y - 0.47);
    float e = length(fp / vec2(0.09, 0.11 * fl));
    float flame = smoothstep(1.0, 0.6, e);
    float core = smoothstep(0.6, 0.0, e);
    float glow = exp(-length(vec2(lx * 0.4, uv.y - 0.47)) * 5.0) * 0.45 * fl;
    acc += vec3(1.0, 0.55, 0.15) * glow;
    acc = mix(acc, vec3(1.0, 0.6, 0.15), flame);
    acc = mix(acc, vec3(1.0, 0.95, 0.7), core * flame);
    col = acc;
  } else if (uEffect == 20) {
    // Party lights
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 3; i++) {
      float fi = float(i);
      vec2 cc = vec2(0.5 + 0.4 * sin(t * (0.5 + fi * 0.2) + fi * 2.0), 0.55 + 0.35 * cos(t * (0.6 + fi * 0.15) + fi));
      acc += hsv(fract(fi * 0.33 + t * 0.05), 0.8, 1.0) * smoothstep(0.38, 0.0, length(uv - cc)) * 0.55;
    }
    float wy = 0.10 + 0.06 * sin(uv.x * 3.14159);
    acc = mix(acc, vec3(0.3), smoothstep(0.004, 0.0, abs(uv.y - wy)));
    float n = 12.0;
    float bi = floor(uv.x * n);
    float bx = (bi + 0.5) / n;
    vec2 d = uv - vec2(bx, 0.10 + 0.06 * sin(bx * 3.14159) + 0.035);
    float on = 0.3 + 0.7 * step(0.5, fract(bi / 3.0 - t * 1.2));
    vec3 lc = hsv(fract(bi * 0.17), 0.85, 1.0);
    acc += lc * on * (smoothstep(0.026, 0.018, length(d)) * 1.3 + smoothstep(0.042, 0.0, length(d)) * 0.5);
    col = acc;
  } else if (uEffect == 21) {
    // Gift wrap
    float st = step(0.5, fract((uv.x + uv.y) * 8.0 - t * 0.2));
    vec3 base = mix(c * 0.5, c, st);
    float rib = max(step(abs(uv.x - 0.5), 0.06), step(abs(uv.y - 0.5), 0.06));
    vec3 rc = vec3(1.0, 0.85, 0.3) * (0.8 + 0.2 * sin((uv.x + uv.y) * 40.0 + t * 3.0));
    col = mix(base, rc, rib);
    vec2 g = floor(uv * vec2(30.0, 20.0));
    float h = hash(g);
    col += vec3(1.0) * pow(0.5 + 0.5 * sin(t * 4.0 + h * 6.28), 30.0) * step(0.85, h);
  }
  gl_FragColor = vec4(col, uOpacity);
}
"""

    const val IMAGE_FS = PRECISION + """
varying vec3 vTex;
uniform sampler2D uTex;
uniform float uOpacity;
void main() {
  vec2 uv = vTex.xy / vTex.z;
  vec4 c = texture2D(uTex, uv);
  gl_FragColor = vec4(c.rgb, c.a * uOpacity);
}
"""

    /** Text (alpha mask) with a glow. uEffect 0 = chosen color, 1 = rainbow. */
    const val TEXT_FS = PRECISION + """
varying vec3 vTex;
uniform sampler2D uTex;
uniform float uTime;
uniform vec3 uColor;
uniform float uOpacity;
uniform int uEffect;
vec3 hsv(float h, float s, float v) {
  vec3 k = clamp(abs(mod(h * 6.0 + vec3(0.0, 4.0, 2.0), 6.0) - 3.0) - 1.0, 0.0, 1.0);
  return v * mix(vec3(1.0), k, s);
}
void main() {
  vec2 uv = vTex.xy / vTex.z;
  float a = texture2D(uTex, uv).a;
  float g = 0.0;
  for (int i = 0; i < 8; i++) {
    float an = float(i) * 0.7854;
    g += texture2D(uTex, uv + vec2(cos(an) * 0.008, sin(an) * 0.02)).a;
  }
  g /= 8.0;
  vec3 col = uEffect == 1 ? hsv(fract(uv.x * 0.6 - uTime * 0.25), 0.75, 1.0)
                          : uColor * (0.8 + 0.2 * sin(uTime * 3.0));
  float glow = g * (0.55 + 0.25 * sin(uTime * 2.0));
  gl_FragColor = vec4(col * (a + (1.0 - a) * 0.8), max(a, glow) * uOpacity);
}
"""

    const val VIDEO_FS = """#extension GL_OES_EGL_image_external : require
precision mediump float;
varying vec3 vTex;
uniform samplerExternalOES uTex;
uniform mat4 uSt;
uniform float uOpacity;
void main() {
  vec2 uv = vTex.xy / vTex.z;
  vec2 tc = (uSt * vec4(uv.x, 1.0 - uv.y, 0.0, 1.0)).xy;
  gl_FragColor = vec4(texture2D(uTex, tc).rgb, uOpacity);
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
