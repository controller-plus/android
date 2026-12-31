// The Pocket core: paint, sound, the shelf with its games, and the result card. See pocket.h.
#include "pocket.h"

extern const PkGame *const pk_catalog[]; extern const int pk_catalog_count;

PkRound pk;
static uint8_t buf[PK_MAX]; static uint32_t rgba[PK_MAX];
static PkPad pad; static uint32_t was; static PkPhase phase; static int mode, choice, still, new_best, shelf_t, over_asked;
static const PkGame *list[8]; static int count, bests[8];
static PkWordAt words[24]; static int word_count;
static int sounds[8], sound_count, buzz; static uint32_t rng = 0x9E3779B9u; static int shapes;

#define RGB(r, g, b) (uint32_t)(0xFF000000u | (uint32_t)(b) << 16 | (uint32_t)(g) << 8 | (uint32_t)(r))
static const uint32_t palette[PK_COLORS] = {
  RGB(0xD6,0xE2,0xB0), RGB(0xB7,0xC8,0x8E), RGB(0x90,0xA6,0x6E), RGB(0x63,0x7C,0x50), RGB(0x3B,0x52,0x39), RGB(0x1A,0x28,0x1F),
  RGB(0xF7,0xF6,0xDC), RGB(0xDB,0x48,0x3B), RGB(0x8C,0x29,0x30), RGB(0xEF,0x90,0x3C), RGB(0xF8,0xCF,0x5A), RGB(0x4B,0x92,0xC4),
  RGB(0x2A,0x47,0x78), RGB(0x92,0xD8,0xD0), RGB(0xF1,0xC0,0x97), RGB(0x86,0x56,0x3B), RGB(0x5C,0xA8,0x4B), RGB(0xBE,0x63,0x8C) };
static const uint8_t darker[PK_COLORS] = { LCD1, LCD2, LCD3, LCD4, LCD5, LCD5, LCD0, WINE, LCD5, WINE, ORANGE, NAVY, LCD5, BLUE, BROWN, LCD5, LCD4, WINE };

// ---- Numbers
uint32_t pk_random(void) { rng ^= rng << 13; rng ^= rng >> 17; rng ^= rng << 5; return rng; }
int pk_range(int a, int b) { return b <= a ? a : a + (int)(pk_random() % (uint32_t)(b - a + 1)); }
float pk_unit(void) { return (float)(pk_random() >> 8) / 16777216.0f; }
int pk_chance(float s) { return pk_unit() < s; }
float pk_sin(float a) {
  const float T = 6.28318531f; a -= T * (float)pk_floor(a / T + 0.5f);          // -pi .. pi
  if (a > 1.57079633f) a = 3.14159265f - a; else if (a < -1.57079633f) a = -3.14159265f - a;
  float q = a * a; return a * (1 + q * (-1.0f / 6 + q * (1.0f / 120 + q * (-1.0f / 5040 + q / 362880))));
}
float pk_cos(float a) { return pk_sin(a + 1.57079633f); }
float pk_sqrt(float v) { return v <= 0 ? 0 : __builtin_sqrtf(v); }
float pk_atan2(float y, float x) {
  float ax = pk_absf(x), ay = pk_absf(y); if (ax + ay < 1e-9f) return 0;
  float t = ay > ax ? ax / ay : ay / ax, q = t * t;
  float a = t * (0.99997726f + q * (-0.33262347f + q * (0.19354346f + q * (-0.11643287f + q * (0.05265332f - q * 0.01172120f)))));
  if (ay > ax) a = 1.57079633f - a; if (x < 0) a = 3.14159265f - a; return y < 0 ? -a : a;
}

// ---- Paint
void pk_clear(int c) { for (int i = 0; i < pk.w * pk.h; i++) buf[i] = (uint8_t)c; }
void pk_dot(int x, int y, int c) { if ((unsigned)x < (unsigned)pk.w && (unsigned)y < (unsigned)pk.h && (unsigned)c < PK_COLORS) buf[y * pk.w + x] = (uint8_t)c; }
int pk_get(int x, int y) { return (unsigned)x < (unsigned)pk.w && (unsigned)y < (unsigned)pk.h ? buf[y * pk.w + x] : PK_NONE; }
void pk_box(int x, int y, int w, int h, int c) {
  int x1 = x + w, y1 = y + h; if (x < 0) x = 0; if (y < 0) y = 0; if (x1 > pk.w) x1 = pk.w; if (y1 > pk.h) y1 = pk.h; if ((unsigned)c >= PK_COLORS) return;
  for (; y < y1; y++) for (int i = x; i < x1; i++) buf[y * pk.w + i] = (uint8_t)c;
}
void pk_dim(int x, int y, int w, int h) {
  int x1 = x + w, y1 = y + h; if (x < 0) x = 0; if (y < 0) y = 0; if (x1 > pk.w) x1 = pk.w; if (y1 > pk.h) y1 = pk.h;
  for (; y < y1; y++) for (int i = x; i < x1; i++) buf[y * pk.w + i] = darker[buf[y * pk.w + i]];
}
void pk_frame(int x, int y, int w, int h, int c) { pk_box(x, y, w, 1, c); pk_box(x, y + h - 1, w, 1, c); pk_box(x, y, 1, h, c); pk_box(x + w - 1, y, 1, h, c); }
void pk_line(int x0, int y0, int x1, int y1, int c) {
  if ((x0 < 0 && x1 < 0) || (y0 < 0 && y1 < 0) || (x0 >= pk.w && x1 >= pk.w) || (y0 >= pk.h && y1 >= pk.h)) return;
  int dx = x1 > x0 ? x1 - x0 : x0 - x1, dy = y1 > y0 ? y0 - y1 : y1 - y0, sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1, e = dx + dy;
  for (int guard = 0; guard < 4000; guard++) { pk_dot(x0, y0, c); if (x0 == x1 && y0 == y1) break; int e2 = 2 * e; if (e2 >= dy) { e += dy; x0 += sx; } if (e2 <= dx) { e += dx; y0 += sy; } }
}
void pk_disc(int cx, int cy, int r, int c) { for (int y = -r; y <= r; y++) { int w = (int)pk_sqrt((float)(r * r + r - y * y)); pk_box(cx - w, cy + y, 2 * w + 1, 1, c); } }
void pk_ring(int cx, int cy, int r, int c) {
  int x = r, y = 0, e = 1 - r;
  while (x >= y) { pk_dot(cx+x,cy+y,c); pk_dot(cx-x,cy+y,c); pk_dot(cx+x,cy-y,c); pk_dot(cx-x,cy-y,c); pk_dot(cx+y,cy+x,c); pk_dot(cx-y,cy+x,c); pk_dot(cx+y,cy-x,c); pk_dot(cx-y,cy-x,c);
    y++; if (e < 0) e += 2 * y + 1; else { x--; e += 2 * (y - x) + 1; } }
}
void pk_tri(float x0, float y0, float x1, float y1, float x2, float y2, int c) {
  float t; if (y1 < y0) { t = x0; x0 = x1; x1 = t; t = y0; y0 = y1; y1 = t; } if (y2 < y0) { t = x0; x0 = x2; x2 = t; t = y0; y0 = y2; y2 = t; } if (y2 < y1) { t = x1; x1 = x2; x2 = t; t = y1; y1 = y2; y2 = t; }
  if (y2 <= y0) return;
  int from = pk_floor(pk_clamp(y0, 0, (float)pk.h) + 0.5f), to = pk_floor(pk_clamp(y2, 0, (float)pk.h) + 0.5f);
  for (int y = from; y < to; y++) {
    float v = (float)y + 0.5f; if (v < y0) v = y0; if (v > y2) v = y2;
    float a = x0 + (x2 - x0) * (v - y0) / (y2 - y0), b = v < y1 ? (y1 > y0 ? x0 + (x1 - x0) * (v - y0) / (y1 - y0) : x1) : (y2 > y1 ? x1 + (x2 - x1) * (v - y1) / (y2 - y1) : x1);
    if (a > b) { t = a; a = b; b = t; } a = pk_clamp(a, -4, (float)pk.w + 4); b = pk_clamp(b, -4, (float)pk.w + 4);
    int l = pk_floor(a + 0.5f), r = pk_floor(b + 0.5f); if (r > l) pk_box(l, y, r - l, 1, c);
  }
}
static int color_of(char ch) {
  switch (ch) { case '0': case '1': case '2': case '3': case '4': case '5': return ch - '0'; case 'w': return CREAM; case 'r': return RED; case 'd': return WINE; case 'o': return ORANGE;
    case 'y': return GOLD; case 'b': return BLUE; case 'n': return NAVY; case 'a': return AQUA; case 's': return SKIN; case 'k': return BROWN; case 'g': return LEAF; case 'p': return PLUM; default: return PK_NONE; }
}
int pk_art_w(PkArt a) { int w = 0; if (a.h > 0) while (a.rows[0][w]) w++; return w; }
// Rows may be shorter than the first one: what is missing is clear.
static int art_at(PkArt a, int w, int x, int y) { if (x < 0 || y < 0 || x >= w || y >= a.h) return PK_NONE; const char *r = a.rows[y]; for (int i = 0; i < x; i++) if (!r[i]) return PK_NONE; return r[x] ? color_of(r[x]) : PK_NONE; }
void pk_art(PkArt a, int x, int y, int flags) {
  int w = pk_art_w(a), flash = flags >> 8;
  for (int j = 0; j < a.h; j++) { const char *r = a.rows[j]; int yy = y + (flags & PK_FLIP_Y ? a.h - 1 - j : j);
    for (int i = 0; i < w && r[i]; i++) { int c = color_of(r[i]); if (c != PK_NONE) pk_dot(x + (flags & PK_FLIP_X ? w - 1 - i : i), yy, flash ? flash - 1 : c); } }
}
void pk_art_mid(PkArt a, float x, float y, int flags) { pk_art(a, pk_round(x - (float)pk_art_w(a) / 2), pk_round(y - (float)a.h / 2), flags); }
void pk_art_zoom(PkArt a, float x, float y, float zoom, int flags) {
  int w = pk_art_w(a), flash = flags >> 8; if (zoom <= 0.02f || !w) return;
  int W = pk_round((float)w * zoom), H = pk_round((float)a.h * zoom); if (W < 1) W = 1; if (H < 1) H = 1; if (W > 800 || H > 800) return;
  int left = pk_round(x - (float)W / 2), top = pk_round(y) - H;
  for (int j = top < 0 ? -top : 0; j < H && top + j < pk.h; j++) for (int i = left < 0 ? -left : 0; i < W && left + i < pk.w; i++) {
    int u = i * w / W, v = j * a.h / H, c = art_at(a, w, flags & PK_FLIP_X ? w - 1 - u : u, flags & PK_FLIP_Y ? a.h - 1 - v : v); if (c != PK_NONE) pk_dot(left + i, top + j, flash ? flash - 1 : c); }
}
void pk_art_turn(PkArt a, float x, float y, float angle, float zoom, int flags) {
  int w = pk_art_w(a), flash = flags >> 8; if (zoom <= 0.02f || !w) return;
  float s = pk_sin(angle) / zoom, k = pk_cos(angle) / zoom, R = pk_sqrt((float)(w * w + a.h * a.h)) * zoom / 2 + 1; if (R > 300) return;
  for (int j = pk_floor(y - R); j <= pk_floor(y + R); j++) for (int i = pk_floor(x - R); i <= pk_floor(x + R); i++) {
    if ((unsigned)i >= (unsigned)pk.w || (unsigned)j >= (unsigned)pk.h) continue;
    float dx = (float)i + 0.5f - x, dy = (float)j + 0.5f - y, u = dx * k + dy * s + (float)w / 2, v = -dx * s + dy * k + (float)a.h / 2;
    int uu = pk_floor(u), vv = pk_floor(v); if (flags & PK_FLIP_X) uu = w - 1 - uu; if (flags & PK_FLIP_Y) vv = a.h - 1 - vv;
    int c = art_at(a, w, uu, vv); if (c != PK_NONE) pk_dot(i, j, flash ? flash - 1 : c); }
}

// ---- Digits and signs, 5 x 7
static const uint8_t glyphs[][7] = {
  {14,27,27,27,27,27,14},{6,14,6,6,6,6,15},{30,3,3,14,24,24,31},{30,3,3,14,3,3,30},{27,27,27,31,3,3,3},{31,24,24,30,3,3,30},{14,24,24,30,27,27,14},{31,3,3,6,6,12,12},{14,27,27,14,27,27,14},{14,27,27,15,3,3,14},
  {0,4,4,31,4,4,0},{0,0,0,31,0,0,0},{0,0,27,14,14,27,0},{1,3,2,4,8,24,16},{0,6,6,0,6,6,0},{25,26,2,4,8,11,19},{12,12,12,12,12,0,12},{30,3,3,14,12,0,12},{0,0,0,0,0,6,6},
  {14,27,27,31,27,27,27},{30,27,27,30,27,27,30},{27,27,14,4,14,27,27},{27,27,27,14,12,12,12},{24,24,24,24,24,24,31},{30,27,27,30,30,27,27} };
static const char signs[] = "0123456789+-x/:%!?.ABXYLR";
static void glyph(int x, int y, int g, int c, int z) { for (int j = 0; j < 7; j++) for (int i = 0; i < 5; i++) if (glyphs[g][j] >> (4 - i) & 1) { if (z == 1) pk_dot(x + i, y + j, c); else pk_box(x + i * z, y + j * z, z, z, c); } }
void pk_sign(int x, int y, char s, int c) { for (int i = 0; signs[i]; i++) if (signs[i] == s) { glyph(x, y, i, c, 1); return; } }
static int digits(int v, int *out) { int n = 0; if (v < 0) v = 0; do { out[n++] = v % 10; v /= 10; } while (v && n < 9); return n; }
void pk_num(int x, int y, int v, int c) { int d[10], n = digits(v, d); for (int i = 0; i < n; i++) glyph(x + i * 6, y, d[n - 1 - i], c, 1); }
void pk_num_right(int x, int y, int v, int c) { int d[10], n = digits(v, d); for (int i = 0; i < n; i++) glyph(x - (i + 1) * 6 + 1, y, d[i], c, 1); }
void pk_num_big(int x, int y, int v, int c, int z) { int d[10], n = digits(v, d), left = x - (n * 6 - 1) * z / 2; for (int i = 0; i < n; i++) glyph(left + i * 6 * z, y, d[n - 1 - i], c, z); }
void pk_heart(int x, int y, int full) {
  static const char *const on[] = {".55.55.","5rr5rr5","5wrrrr5","5rrrrd5",".5rrd5.","..5d5..","...5..."}, *const off[] = {".55.55.","5225225","5222225","5222225",".52225.","..525..","...5..."};
  pk_art(full ? PK_ART(on) : PK_ART(off), x, y, 0);
}
// The four face keys wear the colours they have on the phone: a picture of a key must look like the key.
static uint8_t caps[4] = {RED, GOLD, BLUE, LEAF};
static int face_of(uint32_t key) { return key == PK_A ? 0 : key == PK_B ? 1 : key == PK_X ? 2 : key == PK_Y ? 3 : -1; }
static int cap_of(uint32_t key) { int i = face_of(key); return i < 0 ? LCD0 : caps[i]; }
static int ink_on(int c) { return c == GOLD || c == ORANGE || c == AQUA || c == SKIN || c == CREAM || c <= LCD2 ? LCD5 : CREAM; }
static float hue_of(int r, int g, int b, int *low, int *high) {
  int hi = r > g ? r : g, lo = r < g ? r : g; if (b > hi) hi = b; if (b < lo) lo = b; *low = lo; *high = hi;
  float d = (float)(hi - lo); if (d < 1) return 0;
  float h = hi == r ? (float)(g - b) / d : hi == g ? 2 + (float)(b - r) / d : 4 + (float)(r - g) / d; return h < 0 ? h + 6 : h;   // 0..6, red 0, green 2, blue 4
}
void pk_button(int index, uint32_t rgb) {
  if (index < 0 || index > 3) return;
  int lo, hi; float h = hue_of(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, &lo, &hi);
  if ((hi - lo) * 5 < hi || hi < 48) { caps[index] = hi > 165 ? CREAM : hi > 100 ? LCD2 : LCD5; return; }   // white, gray, black
  float best = 99; for (int c = RED; c < PK_COLORS; c++) {
    int l, v; float d = pk_absf(hue_of(palette[c] & 255, palette[c] >> 8 & 255, palette[c] >> 16 & 255, &l, &v) - h), e = (float)(v - hi) / 255; if (d > 3) d = 6 - d;
    d = d * d + e * e; if (d < best) { best = d; caps[index] = (uint8_t)c; }
  }
}
void pk_key_big(int x, int y, uint32_t key, int down) {
  static const char *const cap[] = {"...55555...","..5wwwww5..",".5w00000w5.","5w0000000w5","50000000005","50000000005","50000000005","50000000005",".500000005.","..5000005..","...55555..."};
  int i = face_of(key), c = cap_of(key), ink = ink_on(c); if (i < 0) return;
  pk_art(PK_ART(cap), x, y + down, 0); if (!down) pk_box(x + 3, y + 11, 5, 1, LCD5);
  for (int j = 1; j < 10; j++) for (int k = 1; k < 10; k++) { int p = pk_get(x + k, y + down + j); if (p == LCD0) pk_dot(x + k, y + down + j, down || j > 8 ? darker[c] : c); else if (p == CREAM && c == CREAM) pk_dot(x + k, y + down + j, LCD0); }
  static const uint8_t shape[4][5] = {{17,10,4,10,17},{14,17,17,17,14},{31,17,17,17,31},{4,10,10,17,31}};
  if (shapes) { for (int j = 0; j < 5; j++) for (int k = 0; k < 5; k++) if (shape[i][j] >> (4 - k) & 1) pk_dot(x + 3 + k, y + 3 + down + j, ink); }
  else pk_sign(x + 3, y + 2 + down, "ABXY"[i], ink);
}
void pk_key(int x, int y, uint32_t key, int down) {
  static const char *const cap[] = {"..55555..",".5000005.","500000005","500000005","500000005","500000005","500000005",".5000005.","..55555.."};
  int c = cap_of(key), ink = ink_on(c);
  pk_art(PK_ART(cap), x, y + down, 0); if (!down) pk_box(x + 2, y + 9, 5, 1, LCD5);
  for (int j = 1; j < 8; j++) for (int i = 1; i < 8; i++) if (pk_get(x + i, y + down + j) == LCD0) pk_dot(x + i, y + down + j, down ? darker[c] : c);
  static const uint8_t arrow[4][5] = {{4,14,31,4,4},{4,4,31,14,4},{4,12,31,12,4},{4,6,31,6,4}};
  int a = key == PK_UP ? 0 : key == PK_DOWN ? 1 : key == PK_LEFT ? 2 : key == PK_RIGHT ? 3 : -1;
  if (a >= 0) { for (int j = 0; j < 5; j++) for (int i = 0; i < 5; i++) if (arrow[a][j] >> (4 - i) & 1) pk_dot(x + 2 + i, y + 2 + down + j, LCD5); return; }
  static const uint8_t small[8][5] = {{6,9,15,9,9},{14,9,14,9,14},{9,9,6,9,9},{9,9,7,1,6},{9,6,6,9,0},{6,9,9,6,0},{15,9,9,15,0},{0,6,6,15,0}};   // letters, then cross, circle, square, triangle
  int g = key == PK_A ? 0 : key == PK_B ? 1 : key == PK_X ? 2 : key == PK_Y ? 3 : -1; if (g >= 0 && shapes) g += 4;
  if (g >= 0) for (int j = 0; j < 5; j++) for (int i = 0; i < 4; i++) if (small[g][j] >> (3 - i) & 1) pk_dot(x + 3 + i, y + 2 + down + j, ink);
}
void pk_hud(int hearts, int most, int seconds) {
  pk_box(0, 0, pk.w, PK_HUD - 1, LCD1); pk_box(0, PK_HUD - 1, pk.w, 1, LCD5);
  for (int i = 0; i < most; i++) pk_heart(2 + i * 8, 2, i < hearts);
  if (seconds >= 0) { int x = most ? pk.w / 2 - 12 : 3, m = seconds / 60, s = seconds % 60, c = seconds <= 10 && (pk.frame / 15) % 2 ? RED : LCD5;
    pk_num(x, 2, m, c); pk_sign(x + 6, 2, ':', c); pk_num(x + 12, 2, s / 10, c); pk_num(x + 18, 2, s % 10, c); }
  pk_num_right(pk.w - 3, 2, pk.score, LCD5);
}

// ---- Bursts
static struct { float x, y, vx, vy; uint8_t c, life, weight; } bits[160]; static int bit_next;
void pk_bits_clear(void) { for (int i = 0; i < 160; i++) bits[i].life = 0; }
static void bit(float x, float y, float vx, float vy, int c, int life, int weight) { bits[bit_next].x = x; bits[bit_next].y = y; bits[bit_next].vx = vx; bits[bit_next].vy = vy; bits[bit_next].c = (uint8_t)c; bits[bit_next].life = (uint8_t)life; bits[bit_next].weight = (uint8_t)weight; bit_next = (bit_next + 1) % 160; }
void pk_burst(float x, float y, int n, float speed, int c1, int c2) { for (int i = 0; i < n; i++) { float a = pk_unit() * 6.283f, v = speed * (0.35f + 0.65f * pk_unit()); bit(x, y, pk_cos(a) * v, pk_sin(a) * v - speed * 0.4f, i & 1 ? c2 : c1, pk_range(14, 32), 1); } }
void pk_puff(float x, float y, int n, int c) { for (int i = 0; i < n; i++) bit(x + pk_unit() * 4 - 2, y + pk_unit() * 2 - 1, pk_unit() * 0.6f - 0.3f, -0.1f - 0.25f * pk_unit(), c, pk_range(10, 22), 0); }
void pk_bits_step(void) { for (int i = 0; i < 160; i++) if (bits[i].life) { bits[i].life--; bits[i].x += bits[i].vx; bits[i].y += bits[i].vy; if (bits[i].weight) bits[i].vy += 0.09f; } }
void pk_bits_draw(float cx, float cy) { for (int i = 0; i < 160; i++) if (bits[i].life) { int s = bits[i].life > 10 ? 2 : 1; pk_box(pk_floor(bits[i].x - cx), pk_floor(bits[i].y - cy), s, s, bits[i].c); } }

// ---- Words
static const char *const table[W_COUNT] = { "", "PLAY", "AGAIN", "SCORE", "BEST {0}", "NEW BEST!", "READY?", "GO!", "NICE!", "PERFECT!", "LEVEL {0}", "WAVE {0}", "LAP {0}", "FINISH!",
  "TIME UP!", "OUT!", "HOME RUN!", "STRIKE!", "BITE!", "WAIT", "SWING!", "PULL!", "STAGE CLEAR!", "COMBO {0}", "K.O.!", "EASY", "PAUSED" };
static void say(int id, int number, int x, int y, int size, int align, int c, int width) {
  if (word_count >= 24) return; PkWordAt *w = &words[word_count++]; w->id = (int16_t)id; w->x = (int16_t)x; w->y = (int16_t)y; w->size = (uint8_t)size; w->align = (uint8_t)align; w->color = (uint8_t)c; w->shade = 255; w->number = number; w->width = (int16_t)width;
}
void pk_say(PkWordId id, int number, int x, int y, int size, int align, int c) { if (id > W_NONE && id < W_COUNT) say(id, number, x, y, size, align, c, align == PK_MIDDLE ? pk.w - 8 : pk.w - x); }
const char *pk_word(int id) {
  if (id > 0 && id < W_COUNT) return table[id];
  if (id >= 1000 && id < 1000 + 4 * count) { const PkGame *g = list[(id - 1000) / 4]; const char *t = (id & 3) == 0 ? g->name : (id & 3) == 1 ? g->how : (id & 3) == 2 ? g->left.label : g->right.label; return t ? t : ""; }
  return "";
}

// ---- Sound: a pulse with a slide, or noise, with a short decay. One line for each sound.
void pk_sound(int id) { if (!pk.demo && sound_count < 8) sounds[sound_count++] = id; }
void pk_buzz(int s) { if (!pk.demo && s > buzz) buzz = s; }
int pk_next_sound(void) { if (!sound_count) return -1; int id = sounds[0]; for (int i = 1; i < sound_count; i++) sounds[i - 1] = sounds[i]; sound_count--; return id; }
int pk_next_buzz(void) { int b = buzz; buzz = 0; return b; }
typedef struct { float f0, f1, seconds, duty, noise, volume, f2, at; } Tone;  // from f0 slides to f1; from the share `at` on it plays f2 instead
static const Tone tones[S_COUNT] = {
  [S_SELECT] = {660,660,.11f,.5f,0,.5f,990,.4f}, [S_MOVE] = {520,520,.035f,.5f,0,.35f,0,1}, [S_JUMP] = {240,620,.16f,.5f,0,.45f,0,1}, [S_COIN] = {988,988,.26f,.5f,0,.4f,1319,.22f},
  [S_GEM] = {784,784,.42f,.25f,0,.45f,1568,.3f}, [S_HIT] = {300,120,.09f,.25f,.45f,.55f,0,1}, [S_HURT] = {420,90,.3f,.25f,.2f,.55f,0,1}, [S_BOOM] = {150,34,.5f,.5f,.9f,.7f,0,1},
  [S_SHOOT] = {1200,280,.1f,.25f,0,.3f,0,1}, [S_POWER] = {330,990,.36f,.5f,0,.45f,1320,.7f}, [S_WIN] = {523,784,.7f,.5f,0,.5f,1047,.45f}, [S_OVER] = {392,98,.75f,.5f,0,.5f,0,1},
  [S_SPLASH] = {900,200,.3f,.5f,1,.4f,0,1}, [S_TICK] = {1500,1500,.018f,.5f,0,.3f,0,1}, [S_WHOOSH] = {300,1400,.24f,.5f,.95f,.3f,0,1}, [S_BOUNCE] = {190,330,.07f,.5f,0,.45f,0,1} };
int pk_sound_render(int id, float *out, int most, int rate) {
  if ((unsigned)id >= S_COUNT || rate < 8000) return 0; Tone t = tones[id]; int n = (int)(t.seconds * (float)rate); if (n > most) n = most;
  float ph = 0, held = 0, low = 0; uint32_t r = 0x1234567u; int left = 0;
  for (int i = 0; i < n; i++) {
    float k = (float)i / (float)n, f = t.f2 > 0 && k >= t.at ? t.f2 : t.f0 + (t.f1 - t.f0) * (t.at > 0 ? pk_minf(1, k / t.at) : k); ph += f / (float)rate; ph -= (float)pk_floor(ph);
    if (--left <= 0) { r ^= r << 13; r ^= r >> 17; r ^= r << 5; held = (float)(r >> 8) / 8388608.0f - 1; left = (int)((float)rate / (f * 8 + 400)) + 1; }
    float v = (ph < t.duty ? 1.0f : -1.0f) * (1 - t.noise) + held * t.noise, e = pk_minf(1, (float)i / ((float)rate * 0.002f)) * (1 - k) * (t.f2 > 0 && k < t.at ? 1.0f : 1 - k * 0.5f);
    low += (v * e * t.volume - low) * 0.55f; out[i] = low;                       // the soft edge of a small speaker
  }
  return n;
}

// ---- The shelf, the round and the result
static const PkGame *game(void) { return count ? list[choice] : 0; }
static void open_round(int demo) {
  const PkGame *g = game(); if (!g) return; pk.w = g->mode == PK_REMOTE ? PK_TALL_W : PK_W; pk.h = g->mode == PK_REMOTE ? PK_TALL_H : PK_H;
  pk.score = 0; pk.frame = 0; pk.charge = 1; pk.demo = demo; pk.best = bests[choice]; over_asked = 0; still = 0; new_best = 0; pk_bits_clear(); g->start();
}
void pk_boot(int m, uint32_t seed) {
  mode = m; count = 0; choice = 0; rng = seed ? seed : 0x9E3779B9u; for (int i = 0; i < 4; i++) pk_random();
  for (int i = 0; i < pk_catalog_count && count < 8; i++) if ((int)pk_catalog[i]->mode == m) { list[count] = pk_catalog[i]; bests[count++] = 0; }
  phase = PK_SHELF; was = 0xFFFFFFFFu; sound_count = 0; buzz = 0; shelf_t = 0; open_round(1);
}
void pk_choose(int i) { if (!count) return; choice = (i % count + count) % count; phase = PK_SHELF; shelf_t = 0; open_round(1); }
void pk_begin(void) { if (!count) return; phase = PK_PLAY; open_round(0); was = 0xFFFFFFFFu; }
void pk_leave(void) { if (!count) return; phase = PK_SHELF; shelf_t = 0; open_round(1); was = 0xFFFFFFFFu; }
void pk_over(void) { over_asked = 1; }
void pk_pause(void) { if (phase == PK_PLAY && !over_asked) { phase = PK_PAUSED; still = 0; } }
void pk_shapes(int on) { shapes = on; }
int pk_wants_sticks(void) { return count && list[choice]->sticks; }
static void arrow(int x, int y, int right, int c) { for (int i = 0; i < 6; i++) pk_box(right ? x - i : x + i, y - i, 2, 2 * i + 1, c); }
static void shelf_draw(void) {
  int H = 38, y = pk.h - H, mid = pk.w / 2;
  pk_box(0, y, pk.w, H, LCD5); pk_box(0, y + 1, pk.w, 1, LCD3);
  say(1000 + 4 * choice, 0, mid, y + 9, 16, PK_MIDDLE, GOLD, pk.w - 40); say(1001 + 4 * choice, 0, mid, y + 27, 8, PK_MIDDLE, LCD0, pk.w - 8);
  // How a round starts: a key on the edge of the bar that can be tapped, with the controller's own key in front where it has one.
  int key = mode == PK_GAMEPAD || mode == PK_REMOTE, half = key ? 28 : 23, top = y - 6, lit = (shelf_t / 24) % 2;
  pk_box(mid - half - 1, top - 1, half * 2 + 2, 15, LCD5); pk_box(mid - half, top, half * 2, 13, lit ? CREAM : GOLD); pk_box(mid - half + 1, top + 1, half * 2 - 2, 11, lit ? LCD4 : LCD5);
  if (key) pk_key(mid - half + 3, top + 2, PK_A, 0); say(W_PLAY, 0, key ? mid + 6 : mid, top + 3, 8, PK_MIDDLE, lit ? CREAM : GOLD, 38);
  if (count > 1) { int off = (shelf_t / 20) % 2; arrow(5 - off, y + 16, 0, CREAM); arrow(pk.w - 7 + off, y + 16, 1, CREAM);
    for (int i = 0; i < count; i++) { int left = i < count / 2, n = left ? count / 2 - i : i - count / 2 + 1; pk_box(left ? mid - half - 1 - n * 8 : mid + half + 1 + n * 8 - 4, y - 1, 4, 3, i == choice ? GOLD : LCD3); } }
}
static void result_draw(void) {
  int w = pk.w - 44, h = 66, x = 22, y = (pk.h - h) / 2 + 4, mid = pk.w / 2; pk_dim(0, 0, pk.w, pk.h);
  pk_box(x + 2, y + 3, w, h, LCD5); pk_box(x, y, w, h, LCD0); pk_frame(x, y, w, h, LCD5); pk_frame(x + 2, y + 2, w - 4, h - 4, LCD2);
  say(new_best ? W_NEW_BEST : W_SCORE, 0, mid, y + 7, 8, PK_MIDDLE, new_best ? RED : LCD4, w - 12); pk_num_big(mid, y + 19, pk.score, LCD5, 3);
  if (!new_best) say(W_BEST, bests[choice], mid, y + 43, 8, PK_MIDDLE, LCD4, w - 12); else for (int i = 0; i < 3; i++) pk_disc(mid - 14 + i * 14, y + 47, 2, (still / 8 + i) % 3 ? GOLD : ORANGE);
  if (still > 30) { int b = (still / 24) % 2; pk_box(mid - 25, y + 53, 50, 11, LCD5); say(W_AGAIN, 0, mid, y + 55, 8, PK_MIDDLE, b ? GOLD : CREAM, 46); }
}
static void paused_draw(void) {
  int mid = pk.w / 2, y = pk.h / 2 - 14; pk_dim(0, 0, pk.w, pk.h); pk_box(mid - 52, y, 104, 34, LCD5); pk_frame(mid - 50, y + 2, 100, 30, LCD3);
  say(W_PAUSED, 0, mid, y + 9, 16, PK_MIDDLE, (still / 30) % 2 ? CREAM : LCD1, 92);
}
PkPad *pk_pad(void) { return &pad; }
static int going(const PkPad *p) {  // what starts a round, on every controller
  if (p->pressed & (PK_A | PK_START)) return 1; static float gas; int g = mode == PK_WHEEL && p->gas > 0.6f && gas <= 0.6f; gas = p->gas; return g;
}
// On the gamepad the left stick and the arrows are one thing: a game may read either of them.
static void join_stick(void) {
  static uint32_t held; if (mode != PK_GAMEPAD) return; const float on = 0.5f, off = 0.35f; uint32_t k = 0;
  if (pad.lx < (held & PK_LEFT ? -off : -on)) k |= PK_LEFT; if (pad.lx > (held & PK_RIGHT ? off : on)) k |= PK_RIGHT; if (pad.ly < (held & PK_UP ? -off : -on)) k |= PK_UP; if (pad.ly > (held & PK_DOWN ? off : on)) k |= PK_DOWN; held = k;
  if (!k && pk_absf(pad.lx) < 0.15f && pk_absf(pad.ly) < 0.15f) { float x = (pad.keys & PK_RIGHT ? 1.0f : 0) - (pad.keys & PK_LEFT ? 1.0f : 0), y = (pad.keys & PK_DOWN ? 1.0f : 0) - (pad.keys & PK_UP ? 1.0f : 0), d = x != 0 && y != 0 ? 0.7071f : 1; pad.lx = x * d; pad.ly = y * d; }
  pad.keys |= k;
}
void pk_tick(void) {
  const PkGame *g = game(); word_count = 0; if (!g) return; join_stick();
  pad.pressed = pad.keys & ~was; pad.released = ~pad.keys & was; if (was == 0xFFFFFFFFu) pad.pressed = pad.released = 0; was = pad.keys;
  int go = going(&pad);
  if (phase == PK_SHELF) {
    shelf_t++; int turn = pad.pressed & PK_RIGHT ? 1 : pad.pressed & PK_LEFT ? -1 : 0;
    if (pad.tap) { if (pad.tap_x < 28) turn = -1; else if (pad.tap_x >= pk.w - 28) turn = 1; else go = 1; }
    if (go) { sounds[0] = S_SELECT; sound_count = 1; buzz = PK_MEDIUM; phase = PK_PLAY; open_round(0); }
    else if (turn && count > 1) { choice = (choice + turn + count) % count; shelf_t = 0; open_round(1); sounds[0] = S_MOVE; sound_count = 1; buzz = PK_LIGHT; g = game(); }
  }
  g = game();
  if (phase == PK_SHELF) {
    static PkPad robot; uint32_t before = robot.keys; PkPad none = {0}; if (pk.frame == 0) before = 0; robot = none; g->bot(&robot); robot.pressed = robot.keys & ~before; robot.released = ~robot.keys & before;
    if (over_asked) { if (++still > 90) open_round(1); } else { g->step(&robot); pk.frame++; }
    g->draw(); shelf_draw();
  } else if (phase == PK_PAUSED) {
    still++; g->draw(); paused_draw(); if (still > 12 && (pad.pressed || pad.tap || go)) { phase = PK_PLAY; still = 0; sounds[0] = S_SELECT; sound_count = 1; }
  } else if (phase == PK_PLAY) {
    if (pad.pressed & PK_START && pk.frame > 0 && !over_asked) { pk_pause(); g->draw(); pad.tap = 0; pad.swing = 0; return; }
    PkPad now = pad; if (pk.frame == 0) now.pressed = now.released = 0; now.tap = now.tap && pk.frame > 0;
    if (!over_asked) { g->step(&now); pk.frame++; }
    g->draw();
    if (over_asked && ++still > 40) { phase = PK_RESULT; still = 0; new_best = pk.score > bests[choice] && pk.score > 0; if (new_best) bests[choice] = pk.score; sounds[0] = new_best ? S_WIN : S_OVER; sound_count = 1; }
  } else {
    still++; g->draw(); result_draw(); if (still > 30 && (go || pad.tap)) { sounds[0] = S_SELECT; sound_count = 1; buzz = PK_MEDIUM; phase = PK_PLAY; open_round(0); }
  }
  pad.tap = 0; pad.swing = 0;
}
const uint8_t *pk_pixels(void) { return buf; }
const uint32_t *pk_rgba(void) { for (int i = 0; i < pk.w * pk.h; i++) rgba[i] = palette[buf[i] < PK_COLORS ? buf[i] : 0]; return rgba; }
int pk_width(void) { return pk.w; } int pk_height(void) { return pk.h; }
int pk_phase(void) { return (int)phase; } int pk_choice(void) { return choice; } int pk_count(void) { return count; }
int pk_words(void) { return word_count; } const PkWordAt *pk_word_at(int i) { return i >= 0 && i < word_count ? &words[i] : 0; }
const char *pk_game_id(int i) { return i >= 0 && i < count ? list[i]->id : ""; } const char *pk_game_name(int i) { return i >= 0 && i < count ? list[i]->name : ""; } const char *pk_game_how(int i) { return i >= 0 && i < count ? list[i]->how : ""; }
static const PkKey *big(int which) { const PkGame *g = game(); return !g ? 0 : which == 0 ? &g->left : which == 1 ? &g->right : &g->extra; }
int pk_key_code(int w) { const PkKey *k = big(w); return k ? (int)k->key : 0; } const char *pk_key_label(int w) { const PkKey *k = big(w); return k && k->label ? k->label : ""; } const char *pk_key_look(int w) { const PkKey *k = big(w); return k && k->look ? k->look : "plain"; }
float pk_key_needs(int w) { const PkKey *k = big(w); return k ? k->needs : 0; } float pk_charge(void) { return pk_clamp(pk.charge, 0, 1); }
int pk_score(void) { return pk.score; } int pk_best(int i) { return i >= 0 && i < count ? bests[i] : 0; } void pk_set_best(int i, int b) { if (i >= 0 && i < count && b > 0) { bests[i] = b; if (i == choice) pk.best = b; } }
