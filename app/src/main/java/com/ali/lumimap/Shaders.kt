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
