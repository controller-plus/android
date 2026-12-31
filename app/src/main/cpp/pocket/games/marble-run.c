// MARBLE RUN. A little wooden labyrinth held in two hands.
#include "../pocket.h"

enum { COLS = 12, ROWS = 9, TILE = 12, SETTLE = 30, SHIELD = 120, FLOATERS = 5 };
static const float radius = 7.6f;

// S start, F flag, * gem, o drain, + extra drain on the way back.
// The pairs after each board are the turns a player might take (column, row).
static const struct {
  char rows[ROWS][COLS + 1];
  const char *route;
} tables[] = {
  { { "...###......",
      ".o.###......",
      "......*...F.",
      "...*....+...",
      "..........##",
      ".S::::o.....",
      "..........*.",
      "...##.......",
      "...##......." }, "D3G2K2" },

  { { "..##........",
      "..##..+...o.",
      ".....*..*...",
      ".F..........",
      ".....##.....",
      "...o.##...S.",
      ".....##.o...",
      ".*...##.....",
      ".....##....." }, "I2F2B3" },

  // @ presses the matching catch on the brass gate.
  { { ".....#......",
      ".@..*#..o...",
      ".....#....F.",
      "...o.=......",
      ".....=..*...",
      ".S...=......",
      "..+..#..o...",
      "....*#......",
      ".....#...###" }, "B1E1E4I4K2" },

  { { "...#....#...",
      "...#..*.#...",
      ".S.#.o..#.F.",
      ".v.#....#.^.",
      ".v.#..+.#.^.",
      ".*........*.",
      "....>>>*....",
      ".o...o....o.",
      "............" }, "B5D6H6K5K2" },

  { { "....#~~~....",
      ".S..#~~o..*.",
      "....#~~~....",
      "..o.#~*~..F.",
      "....#~~~#...",
      "....~~~~#.o.",
      "..*.~~~.#...",
      "....~~o~#.*.",
      ".+..~~~~#..." }, "B5C6F6G3I2K1K3" },

  { { ".....##.....",
      "...o.##..*..",
      ".F...##.....",
      "....B....o..",
      ".......B..##",
      "...*.+....S.",
      ".o......*...",
      ".....B....o.",
      "............" }, "I6G5D5C4B2" },

  { { ".....||.....",
      "...*.||.o...",
      ".o...||...F.",
      "...+.||.....",
      ".S...||..*..",
      ".....||.....",
      "..o..||..o..",
      ".....||...*.",
      ".....||....." }, "D4I4J4K2" },

  { { ".....##.....",
      ".S.*.##.....",
      "..o..##.*.F.",
      ".....##.....",
      "f.........o.",
      ".....+......",
      "...*....*...",
      ".o...##..o..",
      ".....##....." }, "D1D6I6I2K2" },

  { { ".......#....",
      ".@..o..#..*.",
      "....#..#....",
      "..+.#..=..F.",
      ".S..#*.=....",
      "....#..=..o.",
      "..*....#....",
      ".o...@.#.*..",
      ".......#...." }, "B1C1D4D7F7G4J4K3" },

  { { "...#........",
      ".S.#.*..o...",
      "...#..+...F.",
      "...#...###..",
      "..*..o......",
      ".o........*.",
      "...o.#..B...",
      ".*...#....o.",
      ".....#......" }, "C4E4F1H2K2" }
};
enum { TABLES = sizeof tables / sizeof *tables };

typedef struct { int x, y, w, h; char kind; } Wall;
typedef struct { int x, y; char kind; int used, near; } Piece;
typedef struct { int x, y, points, life, color, finish; } Popup;
typedef struct {
  int level, board, mirror, lives, age, won, lost, stop, shield, squash, knock;
  int chain, fuse, tier, twinkle, floatNext;
  Popup up[FLOATERS];
  float x, y, vx, vy, safeX, safeY, roll, tick;
  float zeroX, zeroY, leanX, leanY, meanX, meanY, variance;
  int caught, lip, spin, slip, escape;
  Wall wall[18];
  Piece piece[24];
  char tile[ROWS][COLS];
  int walls, pieces, locks, opening, flagX, flagY, bridge, dark, fan;
  float deck, carry;
  struct { int turn, think, last; float x, y, pace, dx, dy; } pilot;
} Run;
static Run g;

static int left(void) { return (pk.w - COLS * TILE) / 2; }
static int top(void) { return PK_HUD + (pk.h - PK_HUD - ROWS * TILE) / 2 - 1; }
static int bottom(void) { return top() + ROWS * TILE; }
static int cx(int i) { return left() + i * TILE + TILE / 2; }
static int cy(int j) { return top() + j * TILE + TILE / 2; }
static int column(int i) { return g.mirror ? COLS - 1 - i : i; }
static float length(float x, float y) { return pk_sqrt(x * x + y * y); }
static float distance(int x, int y) { return length(g.x - x, g.y - y); }
static char under(void) {
  return g.tile[((int)g.y - top()) / TILE][((int)g.x - left()) / TILE];
}

static void table(void) {
  g = (Run){ .level = g.level, .lives = g.lives, .shield = g.shield, .tier = g.tier,
             .zeroX = g.zeroX, .zeroY = g.zeroY, .chain = g.chain, .fuse = g.fuse };
  g.board = g.level % TABLES;
  g.mirror = (g.level / TABLES) & 1;
  g.dark = g.board == 9;
  g.caught = -1;
  g.pilot.pace = 0.8f + 0.34f * pk_unit();
  pk_bits_clear();

  for (int j = 0; j < ROWS; j++) {
    for (int i = 0; i < COLS; i++) {
      int x = cx(i), y = cy(j);
      char c = tables[g.board].rows[j][column(i)];
      if (c == '+') c = g.level >= TABLES ? 'o' : '.';
      if (c == 'S') {
        g.x = g.safeX = x;
        g.y = g.safeY = y;
        c = g.board == 0 ? ':' : '.';
      }
      if (c == 'F') { g.flagX = x; g.flagY = y; }
      if (c == 'o' || c == '*' || c == '@' || c == 'B') {
        g.piece[g.pieces++] = (Piece){x, y, c, 0, 0};
        if (c == '@') g.locks++;
      }
      if (g.board == 4 && column(i) >= 5 && column(i) <= 7) c = '~';
      if (c == '|') g.bridge = 1;
      if (c == 'f') g.fan = 1;
      g.tile[j][i] = c;
    }
  }

  // Weld adjacent blocks. A flat side has one normal along its whole length.
  for (int j = 0; j < ROWS; j++) for (int i = 0; i < COLS;) {
    char c = g.tile[j][i];
    if (c != '#' && c != '=') { i++; continue; }
    int from = i, y = cy(j) - 6;
    while (i < COLS && g.tile[j][i] == c) i++;
    int x = cx(from) - 6, w = TILE * (i - from);
    int k = 0;
    for (; k < g.walls; k++) {
      Wall *b = &g.wall[k];
      if (b->kind == c && b->x == x && b->w == w && b->y + b->h == y) {
        b->h += TILE;
        break;
      }
    }
    if (k == g.walls) g.wall[g.walls++] = (Wall){x, y, w, TILE, c};
  }
  g.deck = cy(4) - 26;
}

static void start(void) {
  g = (Run){ .lives = 3 };
  table();
}

static void points(int x, int y, int n, int color) {
  if (n > 0) pk_add(n);
  int finish = x == g.flagX && y == g.flagY;
  // On an uphill run leave the space directly above the face clear.
  if (!finish && g.vy < -0.4f && pk_absf(g.vx) < -g.vy)
    x = pk_round(g.x) + (g.x < pk.w/2 ? 23 : -23);
  g.up[g.floatNext] = (Popup){x, y, n, 42, color, finish};
  g.floatNext = (g.floatNext + 1) % FLOATERS;
}

static void loss(int x, int y) {
  g.lives--;
  g.lost = 29;
  g.stop = 4;
  g.fuse = g.chain = 0;
  g.vx = g.vy = 0;
  g.x = x;
  g.y = y;
  points(x, y, -1, RED);
  pk_sound(S_HURT);
  pk_buzz(PK_HEAVY);
  pk_burst(x, y, 15, 1.1f, RED, CREAM);
}

static void knock(float speed) {
  if (speed > 0.65f && !g.knock) {
    g.squash = 5;
    g.knock = 10;
    pk_sound(S_BOUNCE);
    pk_buzz(PK_LIGHT);
    pk_puff(g.x, g.y + 6, 3, LCD0);
  }
}

static void wall(const Wall *b) {
  if (b->kind == '=' && !g.locks) return;
  // Closest point on the inset rectangle, then add the two radii.
  // A closed gate joins the rails above and below without a scallop.
  int end = b->kind == '=' ? -3 : 3;
  float dx = g.x - pk_clamp(g.x, b->x + 3, b->x + b->w - 3);
  float dy = g.y - pk_clamp(g.y, b->y + end, b->y + b->h - end);
  float d = length(dx, dy);
  if (d >= radius + 3 || d < 0.001f) return;
  dx /= d;
  dy /= d;
  g.x += dx * (radius + 3 - d);
  g.y += dy * (radius + 3 - d);
  float into = -(dx * g.vx + dy * g.vy);
  if (into > 0) {
    knock(into);
    float push = into * (into > 0.38f ? 1.24f : 1);
    g.vx += dx * push;
    g.vy += dy * push;
  }
}

static void bound(float *p, float *v, int lo, int hi) {
  float inside = pk_clamp(*p, lo + radius, hi - radius);
  if (inside != *p && (*p - inside) * *v > 0) {
    knock(pk_absf(*v));
    *v *= pk_absf(*v) > 0.38f ? -0.24f : 0;
  }
  *p = inside;
}

static void bump(Piece *p, float d) {
  if (d >= 16 || d < 0.001f) return;
  float nx = (g.x - p->x) / d, ny = (g.y - p->y) / d;
  g.x = p->x + nx * 16;
  g.y = p->y + ny * 16;
  float into = -(g.vx * nx + g.vy * ny);
  if (into < 0) return;
  float impulse = into + (p->used ? 0.4f : 2.25f);
  g.vx += nx * impulse;
  g.vy += ny * impulse;
  if (p->used) return;
  p->used = 18;
  g.stop = 2;
  g.squash = 6;
  pk_sound(S_BOUNCE);
  pk_buzz(PK_MEDIUM);
  pk_burst(g.x - nx * 6, g.y - ny * 6, 9, 0.9f, GOLD, CREAM);
}

// An almost straight shot sinks. Tangential speed buys time on the lip.
// A deliberate lean back out before the last turn saves the marble.
static void rim(Piece *p, int index, float d) {
  if (g.shield || g.escape) return;
  float nx = d > 0.01f ? (g.x - p->x) / d : 1;
  float ny = d > 0.01f ? (g.y - p->y) / d : 0;
  if (d < 14 && !p->used) p->near = 1;
  if (d > 18 && p->near) {
    p->near = 0;
    p->used = 1;
    points(p->x, p->y, 35, GOLD);
    pk_sound(S_COIN);
    pk_buzz(PK_LIGHT);
    pk_burst(p->x, p->y, 6, 0.7f, CREAM, GOLD);
  }
  if (d < 12 && d >= 7.6f) {
    g.vx -= nx * 0.046f;
    g.vy -= ny * 0.046f;
  }
  if (d >= 7.6f || g.caught >= 0) return;
  float tangent = nx * g.vy - ny * g.vx;
  // Even if a safety grate opened directly below us, start on the rim.
  g.x = p->x + nx * 7;
  g.y = p->y + ny * 7;
  g.caught = index;
  g.lip = 22 + pk_round(pk_absf(tangent) * 5);
  g.spin = tangent < 0 ? -1 : 1;
  g.vx = g.vy = 0;
  pk_sound(S_MOVE);
  pk_buzz(PK_LIGHT);
}

static void orbit(float ax, float ay) {
  Piece *p = &g.piece[g.caught];
  float d = distance(p->x, p->y);
  float nx = (g.x - p->x) / d, ny = (g.y - p->y) / d;
  if (nx * ax + ny * ay > 0.27f) {
    g.escape = 15;
    g.caught = -1;
    g.vx = nx + 0.3f * ax;
    g.vy = ny + 0.3f * ay;
    g.squash = 4;
    pk_sound(S_JUMP);
    pk_puff(g.x, g.y, 5, CREAM);
    return;
  }
  if (!--g.lip) { loss(p->x, p->y); return; }
  float r = pk_minf(7.3f, 2 + g.lip * 0.30f), turn = g.spin * 0.066f;
  g.x = p->x + r * (nx * 0.997f - ny * turn);
  g.y = p->y + r * (ny * 0.997f + nx * turn);
  g.roll += 0.65f;
}

static void collect(Piece *p) {
  p->used = 1;
  if (p->kind == '@') {
    if (!--g.locks) g.opening = 16;
    points(p->x, p->y, 50, AQUA);
    pk_burst(p->x, p->y, 10, 1, AQUA, CREAM);
    pk_sound(S_POWER);
    pk_buzz(PK_MEDIUM);
  } else {
    if (g.chain < 5) g.chain++;
    g.fuse = 165;
    points(p->x, p->y, (25 + g.tier * 10) * g.chain, g.tier ? GOLD : AQUA);
    pk_burst(p->x, p->y, 11, 1, CREAM, g.tier ? GOLD : AQUA);
    pk_sound(g.chain > 1 ? S_GEM : S_COIN);
    pk_buzz(PK_LIGHT);
  }
  g.squash = 3;
}

static void move(float ax, float ay) {
  if (g.caught >= 0) { orbit(ax, ay); return; }
  char c = under();
  int ice = c == '~', dir = g.mirror ? -1 : 1;
  float drag = ice ? 0.987f : 0.938f, power = ice ? 0.064f : 0.109f;
  g.vx = drag * g.vx + power * ax;
  g.vy = drag * g.vy + power * ay;
  if (c == ':') g.vx += dir * 0.012f;
  if (c == '>') g.vx += dir * 0.04f;
  if (c == 'v') g.vy += 0.04f;
  if (c == '^') g.vy -= 0.04f;
  if (g.fan && pk_absf(g.y - cy(4)) < 11) g.vx += dir * 0.06f;
  if (g.bridge && c == '|' && pk_absf(g.y - g.deck) < 19) g.y += g.carry;
  float speed = length(g.vx, g.vy);
  if (speed > 2.35f) { g.vx *= 2.35f / speed; g.vy *= 2.35f / speed; }
  float x = g.x, y = g.y;
  g.x += g.vx;
  g.y += g.vy;
  for (int k = 0; k < g.pieces; k++) {
    Piece *p = &g.piece[k];
    if (p->kind == 'B') bump(p, distance(p->x, p->y));
  }
  for (int pass = 0; pass < 2; pass++) {
    for (int k = 0; k < g.walls; k++) wall(&g.wall[k]);
    bound(&g.x, &g.vx, left(), pk.w - left());
    bound(&g.y, &g.vy, top(), bottom());
  }

  float travel = length(g.x - x, g.y - y);
  g.roll += travel;
  g.tick += travel;
  if (g.tick > 36) { g.tick = 0; pk_sound(S_TICK); }
  if (travel > 1.1f && g.age % 6 == 0) pk_puff(x - 5 * g.vx, y - 5 * g.vy + 4, 1, ice ? CREAM : LCD0);

  int safe = 1;
  if (g.bridge) {
    float across = pk_absf(g.x - pk.w / 2);
    if (across < 20) safe = 0;
    if (!g.shield && across < 10 && pk_absf(g.y - g.deck) > 19) {
      if (++g.slip > 7) { loss(pk_round(g.x), pk_round(g.y)); return; }
    } else g.slip = 0;
  }
  for (int i = 0; i < g.pieces; i++) {
    Piece *p = &g.piece[i];
    float d = distance(p->x, p->y);
    if (p->kind == 'o') {
      if (d < 30) safe = 0;
      rim(p, i, d);
    } else if (p->kind != 'B' && !p->used && d < 15.5f) collect(p);
  }
  if (safe) { g.safeX = g.x; g.safeY = g.y; }
  if (!g.locks && distance(g.flagX, g.flagY) < 17) {
    int bonus = 180 - (g.age - SETTLE) / 6;
    points(g.flagX, g.flagY, 100 + (bonus > 0 ? bonus : 0), GOLD);
    g.won = 47;
    g.stop = 3;
    g.squash = 5;
    pk_sound(S_WIN);
    pk_buzz(PK_MEDIUM);
    pk_burst(g.x, g.y, 24, 1.8f, CREAM, GOLD);
    pk_burst(g.x, g.y, 12, 1.4f, LEAF, AQUA);
  }
}

static void measure(const PkPad *in) {
  float dx = in->tilt_x - g.meanX, dy = in->tilt_y - g.meanY;
  g.meanX += dx / g.age;
  g.meanY += dy / g.age;
  g.variance += dx * (in->tilt_x - g.meanX) + dy * (in->tilt_y - g.meanY);
  // A hand being repositioned is a bad level. Keep the previous hold then.
  if (g.age == SETTLE && g.variance < SETTLE * 0.054f) {
    g.zeroX = g.meanX;
    g.zeroY = g.meanY;
  }
}

static float tilt(float raw, float *zero, float *smooth) {
  float delta = raw - *zero;
  // Follow a slowly changing resting hand, but never cancel a held turn.
  if (pk_absf(delta) < 0.065f) *zero += delta * 0.014f;
  *smooth += (delta - *smooth) * 0.32f;
  float force = pk_clamp((pk_absf(*smooth) - 0.044f) / 0.51f, 0, 1);
  return *smooth < 0 ? -force : force;
}

static void step(const PkPad *in) {
  if (g.stop) { g.stop--; return; }
  pk_bits_step();
  for (int i = 0; i < FLOATERS; i++) if (g.up[i].life) g.up[i].life--;
  if (g.squash) g.squash--;
  if (g.won) {
    g.x = pk_mix(g.x, g.flagX + (g.flagX > pk.w/2 ? -6 : 6), 0.16f);
    g.y = pk_mix(g.y, g.flagY + 3, 0.16f);
    if (!--g.won) { g.level++; table(); }
    return;
  }
  if (g.lost) {
    if (--g.lost) return;
    if (!g.lives) { pk_over(); return; }
    g.x = g.safeX;
    g.y = g.safeY;
    g.shield = SHIELD;
    g.caught = -1;
    g.slip = 0;
    g.squash = 6;
    for (int i = 0; i < g.pieces; i++) g.piece[i].near = 0;
    pk_sound(S_MOVE);
    pk_puff(g.x, g.y + 6, 6, LCD0);
    return;
  }

  g.age++;
  if (g.age == 15) {
    pk_puff(g.x - 6, g.y + 6, 3, LCD0);
    pk_puff(g.x + 6, g.y + 6, 3, LCD0);
    pk_sound(S_MOVE);
    pk_buzz(PK_LIGHT);
  }
  if (g.age > SETTLE && g.fuse && !--g.fuse) g.chain = 0;
  if (g.knock) g.knock--;
  if (g.escape) g.escape--;
  if (g.opening) g.opening--;
  if (g.twinkle) g.twinkle--;
  for (int i = 0; i < g.pieces; i++) {
    Piece *p = &g.piece[i];
    if (p->kind == 'B' && p->used) p->used--;
  }
  int tier = (pk.frame >= 20 * PK_FPS) + (pk.frame >= 45 * PK_FPS) + (pk.frame >= 80 * PK_FPS);
  if (tier > g.tier) {
    g.tier = tier;
    g.twinkle = 36;
    pk_sound(S_POWER);
  }
  if (g.bridge) {
    float deck = cy(4) - 26 * pk_cos(g.age * 0.022f);
    g.carry = deck - g.deck;
    g.deck = deck;
  }
  if (g.age <= SETTLE) { measure(in); return; }
  float ax = tilt(in->tilt_x, &g.zeroX, &g.leanX);
  float ay = tilt(in->tilt_y, &g.zeroY, &g.leanY);
  float scale = pk_maxf(1, length(ax, ay));
  move(ax / scale, ay / scale);
  if (g.shield) g.shield--;
}

// Steel reflects the light above and a strip of the room below.
// The face looks into the turn. Only the reflections roll over the surface.
static const char *const steel[] = {
  "......55555......",
  "....55wwwww55....",
  "...5ww00000005...",
  "..5w00000000005..",
  ".5w00000000000a5.",
  ".5w0000000000005.",
  "5wa00000000000aa5",
  "5w000000000000ab5",
  "5a000000000000ab5",
  "5aa0000000000aab5",
  "5ba10000000001ab5",
  ".5ba111000111ab5.",
  ".5nbbaaaaaabban5.",
  "..5nnbbbbbnnna5..",
  "...5abnnnnnba5...",
  "....55aaaaa55....",
  "......55555......" };
static const char *const flat[] = {
  "......5555555......",
  "....55wwww00055....",
  "..55ww00000000a55..",
  ".5ww000000000000a5.",
  ".5w000000000000005.",
  "5w000000000000000a5",
  "5a00000000000000015",
  "5a10000000000000115",
  "5ba1100000000011ab5",
  ".5bba111111111abb5.",
  ".5nnbbaaaaaaabbnn5.",
  "..55annnbbbnnna55..",
  "....55aaaaaaa55....",
  "......5555555......" };
static const char *const look[] = {
  "..55...55..",
  "..5w...5w..",
  "..55...55..",
  "..55...55..",
  "ss..5.5..ss",
  ".....5....." };
static const char *const blink[] = { ".555...555.", "ss..5.5..ss", ".....5....." };
static const char *const gasp[] = {
  "..55...55..",
  "..5w...5w..",
  "..55...55..",
  ".....5.....",
  "ss..5w5..ss",
  ".....5....." };
static const char *const grin[] = {
  "..5.....5..",
  ".5.5...5.5.",
  "...........",
  "ss..555..ss",
  "....5p5....",
  ".....5....." };
static const char *const dizzy[] = {
  ".5.5...5.5.",
  "..5.....5..",
  ".5.5...5.5.",
  "....555....",
  "....5w5....",
  "....555...." };
static const char *const glint0[] = { "..www", ".www.", ".ww..", "w...." };
static const char *const glint1[] = { "..ww.", ".wwww", "wwww.", "ww..." };
static const char *const glint2[] = { "...w.", "..www", ".www.", ".w..." };
static const char *const glint3[] = { "..ww.", ".ww..", "ww...", "....." };
static const char *const sink[] = {
  "...55555...", "..5ww0005..", ".5ww0000a5.", "5w000000005", "5a050005015",
  "5a050505015", ".5b15051b5.", "..5bbabb5..", "...55555..." };
static const char *const last[] = { "..555..", ".5ww05.", "5w000a5", "5a555b5", ".5bbb5.", "..555.." };

static const char *const jewel[] = {
  "...5555555...",
  "..5wwwwwww5..",
  ".5wawabbbab5.",
  "5wabwwabbbbn5",
  "5wwwwwaaaaab5",
  ".5aabwaabbn5.",
  "..5bbwaabn5..",
  "...5baban5...",
  "....5aan5....",
  ".....5b5.....",
  "......5......" };
static const char *const amber[] = {
  "...5555555...",
  "..5wwwwwww5..",
  ".5wywyoooyo5.",
  "5wyowwyooook5",
  "5wwwwwyyyyyo5",
  ".5yyowyyook5.",
  "..5oowyyok5..",
  "...5oyyok5...",
  "....5yyk5....",
  ".....5o5.....",
  "......5......" };
static const char *const rose[] = {
  "...5555555...",
  "..5wwwwwww5..",
  ".5wswspppsp5.",
  "5wspwwsppppn5",
  "5wwwwwsssssp5",
  ".5sspwssppn5.",
  "..5ppwsspn5..",
  "...5psspn5...",
  "....5ssn5....",
  ".....5p5.....",
  "......5......" };
static const char *const plume[] = {
  "55.....",
  "5w55...",
  "5www555",
  ".5w0ww5",
  ".55www5",
  "..5w0a5",
  "...55a5",
  ".....55" };

static const char *const drain[] = {
  "......3333333......",
  "....33555555533....",
  "...3555555555553...",
  "..45ddddddddddd54..",
  ".45ddrrrrrdddddd54.",
  ".5drdd5555555dddd5.",
  "35dd55555555555ddd3",
  "45d55555555555555d4",
  "4555555555555555554",
  "4555555555555555554",
  "4555555555555555554",
  ".55555555555555555.",
  ".35555555555555553.",
  "..455555555555554..",
  "..045544444445540..",
  "...0044333334400...",
  ".....000000000....." };
static const char *const eyes[] = { "rr.......rr", ".yr.....ry.", "..d.....d.." };
static const char *const rimLight[] = { "0.....0", ".00000." };
static const char *const dais[] = {
  ".....555555555.....",
  "...55wwwwyyyyo55...",
  ".55wyy5555555yyo55.",
  "5wyy55gg000gg55yyo5",
  "5wy5gg00000gggg5yo5",
  "5yy5ggggggggggg5oo5",
  "5oyy55ggggggg55yoo5",
  ".5oyyy5555555yyoo5.",
  ".55ooyyyyyyyyoook5.",
  "..555ooooooooo555..",
  ".....555555555....." };
static const char *const flag0[] = {
  "..555..............",
  ".5wy5555555........",
  ".5yo5www55555...555",
  "..555www555ww555ww5",
  "..505www555www55ww5",
  "..505555www555ww555",
  "..505555www555ww555",
  "..505555www555ww555",
  "..505www555www55ww5",
  "..505www555www55ww5",
  "..505555555www55ww5",
  "..505......55555555",
  "..505..............",
  "..505..............",
  "..505..............",
  "..505..............",
  "..505..............",
  ".55y55.............",
  ".55555............." };
static const char *const flag1[] = {
  "..555.........5555.",
  ".5wy55555...55www5.",
  ".5yo5www5555ww5555.",
  "..555www555www5555.",
  "..505www555www5555.",
  "..505555www555www5.",
  "..505555www555www5.",
  "..505555www555www5.",
  "..505www555www5555.",
  "..505www555www5555.",
  "..5055555555555555.",
  "..505....5555......",
  "..505..............",
  "..505..............",
  "..505..............",
  "..505..............",
  "..505..............",
  ".55y55.............",
  ".55555............." };

static const char *const button[] = {
  "....5555555....",
  "..55aaaaaaa55..",
  ".5awwwwwwaaab5.",
  "5awaaa555aaabb5",
  "5awaaa555aaabb5",
  "5aaaaaa5aaaabb5",
  "5aaaaa555aabbb5",
  ".5abbbbbbbbbn5.",
  ".55nnnnnnnnn55.",
  "...555555555..." };
static const char *const latch[] = {
  "...55555...", "..5a555a5..", "..5b5.5b5..", "..5b5.5b5..", ".555555555.",
  "5waaaaaaab5", "5waaa5aaab5", "5waa555aab5", "5baaa5aabb5", ".5bbbbbbb5.", "..5555555.." };
static const char *const spring[] = {
  ".....5555555.....",
  "...55wwwwyyy55...",
  "..5wyoooooooyy5..",
  ".5wyok55555koyy5.",
  ".5yo55wwwww55oy5.",
  "5wyk5wwywyyy5koy5",
  "5wo5wyyywyyyy5oy5",
  "5yo5wyowwwoyy5oo5",
  "5yo5wwwwwwwwo5oo5",
  "5yo5wyowwwoyo5oo5",
  "5yo5oyyywyyoo5ok5",
  ".5ok5ooooooo5ko5.",
  ".5oo55ooooo55oo5.",
  "..5oo5555555ok5..",
  "...55ookkkoo55...",
  ".....5555555....." };
static const char *const rotor0[] = {
  "...5555555...", "..54aaa4445..", ".544baa44445.", "54444ba444445", "5444455544aa5",
  "54445w005aaa5", "54ba50y05ab45", "5aaa500054445", "5aa4455544445", "544444ab44445",
  ".54444aab445.", "..5444aaa45..", "...5555555..." };
static const char *const rotor1[] = {
  "...5555555...", "..544444445..", ".5aa4444abb5.", "54aaa44aaab45", "544ba555aa445",
  "54445w0054445", "544450y054445", "5444500054445", "544aa555ba445", "54baaa44aaa45",
  ".5bba4444aa5.", "..544444445..", "...5555555..." };
static const char *const chevron[] = { "30...", "330..", ".330.", "..330", ".330.", "330..", "30..." };
static const char *const arrow[] = { "330...330", ".330.330.", "..33330..", "...330..." };
static const char *const gust[] = {
  ".............0000..", "............0....0.", ".............0...0.", ".................0.",
  "00000000000000000..", "...................", ".....000000000.....", "..............0....",
  "...........0..0....", "............00....." };
static const char *const flake[] = {
  "...w...", ".w.w.w.", "..w.w..", "wwwwwww", "..w.w..", ".w.w.w.", "...w..." };
static const char *const frost[] = {
  ".........w..", "..w.....w...", ".w.....w..a.", "......w..a..", ".....w..a...", "....w.......",
  "...w........", "...........w", "..........w.", ".a.......w..", "a...........", "............" };

static const char *const grain[] = {
  ".......22222222222...............",
  "..22222.......0000222.......22222",
  "22......22222........2222222.....",
  "......22.....22..................",
  ".....2..2222...222...............",
  "......22000022....222222.........",
  "........2222........0000.........",
  ".....000....2222222222..........." };
static const char *const streak[] = {
  "...............22222222......",
  ".....2222222222........222222",
  "22222..............0000......" };
static const char *const screw[] = {
  "..55555..",
  ".5000115.",
  "501115135",
  "501151235",
  "501512235",
  "515122235",
  "512222345",
  ".5333345.",
  "..55555.." };
static const char *const stud[] = {
  ".5555.", "50yyk5", "5wyok5", "5yook5", ".5kk5.", "..55.." };
static const char *const wing[] = {
  "500000000005....",
  ".511122222205...",
  "..555000000005..",
  ".....5111222205.",
  "......5550000105",
  ".........5111125",
  "..........55555." };
static const char *const medal[] = {
  "....55555....", "..55yyyyy55..", ".5yw44w444y5.", ".5y44wyw44o5.", "5y4wwyyyww4o5",
  "5y44wyyyw44o5", "5o444yyy444o5", ".5o4yy4yy4o5.", ".5oo44444oo5.", "..55ooooo55..", "....55555...." };

static void sparkle(int x, int y, int r, int c) {
  pk_box(x - r, y, 2*r + 1, 1, c);
  pk_box(x, y - r, 1, 2*r + 1, c);
}

static void plank(int x, int y, int w, int h) {
  pk_box(x, y, w, h, LCD1);
  pk_box(x, y, w - 1, 1, LCD0);
  pk_box(x, y + h - 1, w, 1, LCD2);
  pk_box(x + w - 1, y, 1, h, LCD2);
  pk_box(x, y + 1, 1, h - 3, LCD0);
  pk_box(x + 4, y + 3, 2, 1, LCD2);
  pk_dot(x + 4, y + 4, LCD0);
  pk_box(x + w - 6, y + h - 5, 2, 1, LCD2);
  pk_dot(x + w - 6, y + h - 4, LCD0);
}

static void floorboards(void) {
  static const int seam[] = { 48, 98, 68, 107, 54, 87 };
  pk_clear(LCD5);
  for (int i = 0; i < 6; i++) {
    int x = left(), y = top() + i * 18, w = seam[(i + g.board) % 6];
    plank(x, y, w, 18);
    plank(x + w, y, COLS * TILE - w, 18);
    int a = w < 72 ? x + w + 15 : x + 11;
    int b = w < 72 ? x + 7 : x + w + 4;
    pk_art(PK_ART(grain), a + (i * 7) % 20, y + 5, i % 4);
    pk_art(PK_ART(streak), b, y + 7, i % 4);
    pk_box(a + 14, y + 3, 17, 1, LCD2);
    pk_box(a + 34, y + 14, 19, 1, LCD2);
    pk_box(b + 5, y + 13, 13, 1, LCD0);
  }
  pk_dim(left(), top(), pk.w - left() * 2, 3);
  pk_dim(left(), top(), 2, bottom() - top());
}

static void cabinet(void) {
  int x = left(), y = top(), w = pk.w, b = bottom(), mid = w / 2;
  // Recessed playfield and two bubble levels set into the frame.
  pk_box(0, PK_HUD, w, y - PK_HUD, LCD4);
  pk_box(0, b, w, pk.h - b, LCD4);
  pk_box(0, y, x, b - y, LCD4);
  pk_box(w - x, y, x, b - y, LCD4);
  pk_frame(0, PK_HUD, w, pk.h - PK_HUD, LCD5);
  pk_frame(1, PK_HUD + 1, w - 2, pk.h - PK_HUD - 3, LCD2);
  pk_box(2, PK_HUD + 1, w - 4, 1, LCD0);
  pk_box(1, PK_HUD + 2, 1, pk.h - PK_HUD - 6, LCD1);
  pk_frame(x - 1, y - 1, w - 2*x + 2, b - y + 2, LCD5);
  pk_box(x, b + 1, w - 2*x, 1, LCD1);
  pk_box(w - x - 2, y, 2, b - y, LCD0);
  pk_box(x, b - 1, w - 2*x, 1, LCD0);
  for (int k = 0; k < 2; k++) {
    int u = k ? w - 11 : 2;
    pk_art(PK_ART(screw), u, PK_HUD + 2, 0);
    pk_art(PK_ART(screw), u, b + 2, 0);
    pk_box(k ? w - 4 : 3, y + 4, 1, b - y - 8, LCD3);
    int a = k ? w - 51 : 15;
    pk_box(a, y - 7, 36, 1, LCD3);
    pk_box(a + 4, y - 5, 30, 1, LCD3);
    for (int t = 0; t < 3; t++) {
      pk_box(k ? w - 6 : 2, y + 11 + t*40, 4, 2, LCD5);
      pk_box(k ? w - 6 : 2, y + 11 + t*40, 4, 1, LCD2);
    }
    pk_art(PK_ART(wing), mid + (k ? 5 : -21), b + 3, k ? PK_FLIP_X : 0);
  }
  pk_art(PK_ART(medal), mid - 6, b + 2, 0);
  for (int i = 0; i < TABLES; i++) {
    int px = (i < 5 ? 16 : w - 54) + (i % 5) * 8;
    pk_art(PK_ART(stud), px, b + 4, i <= g.board ? 0 : PK_FLASH(LCD5));
    if (i > g.board) pk_box(px + 1, b + 5, 4, 3, LCD3);
    if (i == g.board && (pk.frame / 15) % 2) pk_box(px + 1, b + 5, 4, 2, CREAM);
  }
  pk_box(mid - 23, y - 8, 47, 6, LCD5);
  pk_box(mid - 22, y - 7, 45, 3, LCD3);
  pk_box(mid - 21, y - 7, 43, 1, LCD2);
  for (int i = -2; i <= 2; i++) pk_dot(mid + 9*i, y - 6, LCD5);
  int level = mid + pk_round(pk_clamp(g.leanX * 36, -19, 19));
  pk_box(level - 3, y - 7, 7, 4, LCD5);
  pk_box(level - 2, y - 7, 5, 3, g.age <= SETTLE ? GOLD : AQUA);
  pk_box(level - 2, y - 7, 3, 1, CREAM);
  pk_box(w - 6, cy(4) - 18, 4, 37, LCD5);
  pk_box(w - 5, cy(4) - 17, 2, 35, LCD3);
  int v = cy(4) + pk_round(pk_clamp(g.leanY * 28, -15, 15));
  pk_box(w - 6, v - 3, 4, 7, LCD5);
  pk_box(w - 6, v - 2, 3, 5, g.age <= SETTLE ? GOLD : AQUA);
  pk_box(w - 6, v - 2, 1, 3, CREAM);
}

static void rail(const Wall *b) {
  int x = b->x, y = b->y, w = b->w, h = b->h;
  if (b->kind == '=') {
    int half = g.locks ? h/2 : g.opening + 2;
    for (int i = 0; i < 2; i++) {
      int py = i ? y + h - half : y;
      pk_box(x, py, w, half, LCD5);
      for (int k = 1; k < w - 1; k += 4) {
        pk_box(x + k, py, 2, half, ORANGE);
        pk_box(x + k, py, 1, half, GOLD);
      }
    }
    if (!g.locks) return;
    if (g.locks == 1) pk_art_mid(PK_ART(latch), x + w/2, y + h/2, 0);
    else for (int i = -1; i <= 1; i += 2) pk_art_mid(PK_ART(latch), x + w/2, y + h/2 + 7*i, 0);
    return;
  }
  pk_dim(x + 3, y + 3, w, h);
  pk_dim(x + 2, y + h, w - 2, 2);
  pk_box(x, y + 2, w, h - 4, LCD5);
  pk_box(x + 2, y, w - 4, h, LCD5);
  pk_box(x + 1, y + 1, w - 2, h - 2, LCD5);
  pk_box(x + 1, y + 2, w - 2, h - 5, LCD3);
  pk_box(x + 2, y + 1, w - 4, h - 3, LCD4);
  pk_box(x + 1, y + 2, w - 3, h - 7, LCD1);
  pk_box(x + 2, y + 1, w - 5, 1, LCD0);
  pk_box(x + 1, y + 2, 1, h - 7, LCD0);
  pk_box(x + 2, y + 3, w - 4, h - 7, LCD2);
  pk_box(x + 2, y + h - 3, w - 4, 1, LCD3);
  pk_box(x + 3, y + 4, w - 6, h - 10, LCD3);
  pk_box(x + 4, y + 5, w - 8, h - 12, LCD2);
  if (w >= 24 && h >= 24) {
    pk_box(x + 9, y + 8, w - 15, 1, LCD3);
    pk_box(x + 6, y + 9, 3, 1, LCD3);
    pk_box(x + 6, y + 13, w - 16, 1, LCD3);
    pk_box(x + 10, y + 14, w - 21, 1, LCD1);
  }
  for (int i = 0; i < 2; i++) {
    int px = x + 6 + i*(w-12), py = y + 5 + i*(h-12);
    pk_disc(px, py, 2, LCD4);
    pk_box(px - 1, py - 1, 3, 2, LCD1);
    pk_dot(px - 1, py - 1, LCD0);
  }
}

static void bridge(void) {
  int x = pk.w/2 - 12, y = pk_round(g.deck);
  pk_box(x, top(), 24, ROWS*TILE, LCD5);
  for (int i = 0; i < 2; i++) {
    int a = x + i*21;
    pk_box(a, top(), 3, ROWS*TILE, LCD4);
    for (int j = top(); j < bottom(); j += 8) {
      pk_box(a, j, 3, 4, WINE);
      pk_box(a + 1, j, 1, 3, RED);
    }
    pk_box(x + 6 + i*11, top(), 1, ROWS*TILE, LCD3);
  }
  if (g.shield) {
    int w = (int)pk_minf(12, g.shield / 3);
    for (int j = top() + 2; j < bottom(); j += 6) {
      pk_box(x, j, w, 2, AQUA);
      pk_box(x + 24 - w, j, w, 2, AQUA);
    }
  }
  pk_box(x - 2, y - 18, 28, 37, LCD5);
  for (int i = -2; i <= 2; i++) {
    int v = y + i*7 - 3;
    pk_box(x - 1, v, 26, 6, LCD2);
    pk_box(x, v, 24, 1, LCD0);
    pk_box(x, v + 1, 23, 3, LCD1);
    pk_box(x + 4, v + 2, 2, 2, LCD4);
    pk_box(x + 18, v + 2, 2, 2, LCD4);
    if (i == 2 || i == -2) pk_box(x, v + 2, 24, 2, GOLD);
  }
}

static void surface(void) {
  for (int j = 0; j < ROWS; j++) for (int i = 0; i < COLS; i++) {
    char c = g.tile[j][i];
    int x = cx(i), y = cy(j);
    int phase = c == '^' ? -j : c == 'v' ? j : column(i);
    int on = (g.age / 10 - phase) % 4 == 0;
    if (c == '~') {
      pk_box(x - 6, y - 6, TILE, TILE, AQUA);
      if ((column(i) == 5 && j == 1) || (column(i) == 7 && j == 5))
        pk_art(PK_ART(flake), x - 3, y - 3, 0);
      else if ((i + 2*j) % 3)
        pk_art(PK_ART(frost), x - 6, y - 6, (i+j)%2 ? 0 : PK_FLIP_Y | PK_FLIP_X);
      if (!i || g.tile[j][i-1] != '~') pk_box(x - 6, y - 6, 1, 12, CREAM);
      if (!j || g.tile[j-1][i] != '~') pk_box(x - 6, y - 6, 12, 1, CREAM);
      if (j == ROWS - 1 || g.tile[j+1][i] != '~') pk_box(x - 6, y + 5, 12, 1, BLUE);
    }
    if (c == ':' || c == '>') {
      int f = g.mirror ? PK_FLIP_X : 0;
      if (on) f |= PK_FLASH(LCD0);
      pk_art(PK_ART(chevron), x - 2, y - 3, f);
      if (c == '>') pk_art(PK_ART(chevron), x - 6, y - 3, f);
    }
    if (c == '^' || c == 'v') {
      int f = c == '^' ? PK_FLIP_Y : 0;
      if (on) f |= PK_FLASH(LCD0);
      pk_art(PK_ART(arrow), x - 4, y - 4, f);
      pk_art(PK_ART(arrow), x - 4, y, f);
    }
    if (c == 'f') {
      x += g.mirror ? -3 : 2;
      for (int t = 0; t < 3; t++) {
        int u = (g.age + t*33) % 99;
        int f = (g.mirror ? PK_FLIP_X : 0) | (t == 1 ? PK_FLIP_Y : 0);
        pk_art(PK_ART(gust), x + (g.mirror ? -28-u : 10+u), y - 8 + 3*t, f);
      }
      pk_art(g.age / 5 % 2 ? PK_ART(rotor0) : PK_ART(rotor1), x - 6, y - 6, 0);
    }
  }
  if (g.bridge) bridge();
  for (int i = 0; i < g.walls; i++) rail(&g.wall[i]);
}

static void lit(PkArt art, int x, int y, int flags) {
  if (g.dark) {
    int f = flags | PK_FLASH(LCD1);
    pk_art(art, x-1, y, f);
    pk_art(art, x+1, y, f);
    pk_art(art, x, y-1, f);
    pk_art(art, x, y+1, f);
  }
  pk_art(art, x, y, flags);
}

static void flag(void) {
  int x = g.flagX, y = g.flagY, flip = x > pk.w/2;
  pk_dim(x - 7, y + 3, 17, 4);
  lit(PK_ART(dais), x - 9, y - 5, 0);
  int wave = pk.frame / 12 % 2;
  lit(wave ? PK_ART(flag1) : PK_ART(flag0), x - (flip ? 12 : 6), y - 19, flip ? PK_FLIP_X : 0);
  if (g.locks) pk_art(PK_ART(latch), x - 5, y - 8, 0);
  else if (pk.frame % 68 < 18) sparkle(x + (flip ? -10 : 10), y - 19, pk.frame % 68 / 6, CREAM);
}

static void piece(const Piece *p, int i) {
  int x = p->x, y = p->y;
  if (p->kind == 'o') {
    lit(PK_ART(drain), x - 9, y - 8, 0);
    if (g.shield) {
      int h = (int)pk_minf(11, g.shield / 3);
      for (int t = -1; t <= 1; t++) {
        pk_box(x + t*4, y - 5, 2, h, LCD3);
        pk_box(x + t*4, y - 5, 1, h, AQUA);
      }
    } else if ((pk.frame + 39*i) % 147 < 139) {
      pk_art(PK_ART(eyes), x - 5, y - 1 + (distance(x, y) < 28), 0);
    }
    if (p->near) pk_art(PK_ART(rimLight), x - 3, y + 5, PK_FLASH(RED));
  } else if (p->kind == '@') {
    if (!p->used) {
      pk_dim(x - 5, y + 4, 12, 2);
      pk_art(PK_ART(button), x - 7, y - 5, 0);
      if (g.age / 20 % 2) sparkle(x - 4, y - 3, 1, CREAM);
    } else {
      pk_box(x - 6, y - 2, 13, 6, LCD4);
      pk_box(x - 5, y - 1, 11, 4, LEAF);
      pk_line(x - 3, y, x - 1, y + 2, CREAM);
      pk_line(x - 1, y + 2, x + 4, y - 3, CREAM);
    }
  } else if (p->kind == 'B') {
    pk_dim(x - 5, y + 5, 12, 5);
    int dy = p->used > 11 ? 2 : p->used > 6 ? -1 : 0;
    lit(PK_ART(spring), x - 8, y - 8 + dy, 0);
    if (p->used > 8) pk_ring(x, y + dy, 10 + (18 - p->used)/2, CREAM);
  } else if (!p->used) {
    int t = pk.frame + i*27;
    int bob = pk_round(1.5f * pk_sin(t*0.09f));
    pk_dim(x - 4, y + 4, 9, 2);
    pk_dim(x - 2, y + 6, 5, 1);
    if (g.tier == 3) {
      int f = (t/10)%2 ? PK_FLIP_Y : 0;
      lit(PK_ART(plume), x - 11, y - 7 + bob, f);
      lit(PK_ART(plume), x + 5, y - 7 + bob, f | PK_FLIP_X);
    }
    PkArt gem = g.tier == 2 ? PK_ART(rose) : g.tier ? PK_ART(amber) : PK_ART(jewel);
    lit(gem, x - 6, y - 2 + bob - gem.h/2, 0);
    if (t % 63 < 21 || g.twinkle) {
      int flare = 2 - (int)pk_absf(2 - (t % 21) / 5);
      sparkle(x - 6, y - 6 + bob, flare, CREAM);
      if (g.twinkle) sparkle(x + 6, y + 1, 2 - flare, CREAM);
    }
  }
}

static void darkness(void) {
  // Darken in bands. An unlit rail can still be felt out by its silhouette.
  int x = pk_round(g.x), y = pk_round(g.y);
  for (int i = top(); i < bottom(); i++) {
    for (int n = 0; n < 3; n++) {
      int r = 28 + n*6, dy = i-y;
      int dx = pk_round(pk_sqrt((float)(r*r - dy*dy)));
      pk_dim(left(), i, x - dx - left(), 1);
      pk_dim(x + dx, i, pk.w - left() - x - dx, 1);
    }
  }
}

static void marble(void) {
  int x = pk_round(g.x), y = pk_round(g.y);
  if (!g.lives && !g.lost) return;
  if (g.lost) {
    if (g.lost > 19) {
      pk_art(PK_ART(flat), x - 9, y - 6, 0);
      pk_art(PK_ART(dizzy), x - 5, y - 3, 0);
    } else if (g.lost > 12) pk_art(PK_ART(sink), x - 5, y - 3, 0);
    else if (g.lost > 6) pk_art(PK_ART(last), x - 3, y, 0);
    return;
  }
  int air = g.won ? pk_round(8 * pk_absf(pk_sin((47-g.won)*0.14f))) : 0;
  if (g.age < 15) air = (15 - g.age) * (15 - g.age) / 27;
  pk_dim(x - 5, y + 4, 14, 5);
  pk_dim(x - 3, y + 8, 10, 2);
  pk_box(x - 4, y + 7, 10, 2, LCD4);
  y -= air;
  if (g.shield || g.age < SETTLE) {
    int t = g.shield ? g.shield : SETTLE - g.age;
    for (int i = 0; i < 4; i++) {
      float a = t * 0.07f + i*1.5708f;
      sparkle(x + pk_round(11*pk_cos(a)), y + pk_round(11*pk_sin(a)), 1, g.shield ? AQUA : CREAM);
    }
  }
  int squish = g.squash || (g.age >= 15 && g.age < 20) || g.slip;
  if (squish) pk_art(PK_ART(flat), x - 9, y - 5, 0);
  else {
    pk_art(PK_ART(steel), x - 8, y - 8, 0);
    int frame = (int)(g.roll / 4) % 4;
    PkArt a = frame == 0 ? PK_ART(glint0) : frame == 1 ? PK_ART(glint1) :
              frame == 2 ? PK_ART(glint2) : PK_ART(glint3);
    pk_art(a, x - 6 + (frame == 2), y - 6, 0);
    pk_box(x - 4 + frame*2, y + 5, 2, 1, AQUA);
  }
  int u = x - 5 + pk_round(pk_clamp(g.vx * 0.9f, -1, 1));
  int v = y - 3 + 2*squish + pk_round(pk_clamp(g.vy * 0.7f, -1, 1));
  int close = 0;
  for (int i = 0; i < g.pieces; i++) if (g.piece[i].near) close = 1;
  if (g.won) pk_art(PK_ART(grin), u, v, 0);
  else if (g.caught >= 0 || g.slip) pk_art(PK_ART(dizzy), u, v, 0);
  else if (pk.frame % 163 >= 155 || g.squash > 3) pk_art(PK_ART(blink), u, v + 2, 0);
  else if (close) pk_art(PK_ART(gasp), u, v, 0);
  else pk_art(PK_ART(look), u, v, 0);
  if (pk.frame % 110 < 14) sparkle(x - 5, y - 5, 2, CREAM);
}

static void numbers(void) {
  static const char *const watch[] = {
    "...555...", "...5y5...", ".5555555.", "5www5www5", "5yww5wwy5",
    "5www55ww5", "5wwwwwww5", ".5wwyww5.", "..55555.." };
  for (int i = 0; i < FLOATERS; i++) {
    const Popup *f = &g.up[i];
    if (!f->life) continue;
    int n = f->points < 0 ? -f->points : f->points;
    int w = n >= 100 ? 23 : n >= 10 ? 17 : 11;
    int goal = f->finish;
    int x = (int)pk_clamp(f->x - w/2, goal ? 25 : 2, pk.w - w - (goal ? 13 : 2));
    int y = (int)pk_maxf(PK_HUD + 3, f->y - (goal ? 27 : 17) - (42 - f->life) / 3);
    if (goal) pk_art(PK_ART(watch), x - 11, y - 2, 0);
    for (int j = 0; j < 5; j++) {
      int a = x + (j == 0) - (j == 1), b = y + (j == 2) - (j == 3);
      int c = j < 4 ? LCD5 : f->color;
      pk_sign(a, b, f->points < 0 ? '-' : '+', c);
      pk_num(a + 6, b, n, c);
    }
  }
}

static void draw(void) {
  static const char *const pennant[] = { "5555555", "5ww55w5", "555ww55", "5ww55w5", "5555555", "5......", "5......" };
  static const char *const chip[] = { "..555..", ".5www5.", "5waabb5", ".5aab5.", "..5b5..", "...5..." };
  static const char *const gold[] = { "..555..", ".5www5.", "5wyyoo5", ".5yyo5.", "..5o5..", "...5..." };
  static const char *const pink[] = { "..555..", ".5www5.", "5wsspp5", ".5ssp5.", "..5p5..", "...5..." };
  floorboards();
  surface();
  if (g.dark) darkness();
  cabinet();
  flag();
  for (int i = 0; i < g.pieces; i++) piece(&g.piece[i], i);
  pk_bits_draw(0, 0);
  numbers();
  marble();
  pk_hud(g.lives, 3, -1);
  pk_art(PK_ART(pennant), 34, 2, 0);
  pk_num(44, 2, g.level + 1, LCD5);
  if (g.chain) {
    int x = pk.w / 2 - 10;
    pk_art(g.tier == 2 ? PK_ART(pink) : g.tier ? PK_ART(gold) : PK_ART(chip), x, 2, 0);
    pk_sign(x + 9, 1, 'x', LCD5);
    pk_num(x + 15, 1, g.chain, LCD5);
    pk_box(x, 9, 20 * g.fuse / 165, 1, LCD4);
  }
}

// Steer from the visible position and velocity. Aim for the next bend and
// check the line about six times a second, easing off before the corner.
static void bot(PkPad *p) {
  p->tilt_x = p->tilt_y = 0;
  if (g.age < SETTLE || g.won || g.lost) return;
  const char *route = tables[g.board].route;
  if (g.pilot.think-- <= 0) {
    g.pilot.think = pk_range(6, 12);
    // If a rebound took us around the wrong side of a wall, backtrack.
    if (g.age - g.pilot.last > 140 && g.pilot.turn) {
      g.pilot.turn -= 2;
      g.pilot.last = g.age;
    }
    const char *turn = route + g.pilot.turn;
    int col = turn[0] - 'A';
    float x = cx(column(col)), y = cy(turn[1] - '0');
    int crossing = g.bridge && (col == 3 || col == 8);
    if (crossing) y = g.deck;
    if (length(x - g.x, y - g.y) < 8.5f && turn[2]) {
      g.pilot.turn += 2;
      g.pilot.last = g.age;
      turn += 2;
      col = turn[0] - 'A';
      x = cx(column(col));
      y = cy(turn[1] - '0');
      if (g.bridge && col == 8) y = g.deck;
    }
    float dx = x - g.x, dy = y - g.y;
    float k = pk_minf(0.074f, g.pilot.pace / pk_maxf(length(dx, dy), 1));
    float vx = dx*k, vy = dy*k;
    if (g.bridge && (col == 3 || col == 8)) vy += g.carry * 0.6f;
    g.pilot.dx = pk_clamp(0.33f*vx + 0.52f*(vx-g.vx) + (pk_unit()-0.5f)*0.16f, -0.61f, 0.61f);
    g.pilot.dy = pk_clamp(0.33f*vy + 0.52f*(vy-g.vy) + (pk_unit()-0.5f)*0.16f, -0.61f, 0.61f);
  }
  g.pilot.x = pk_toward(g.pilot.x, g.pilot.dx, 0.054f);
  g.pilot.y = pk_toward(g.pilot.y, g.pilot.dy, 0.054f);
  p->tilt_x = g.pilot.x;
  p->tilt_y = g.pilot.y;
}

const PkGame pk_marble_run = {
  "marble-run", "MARBLE RUN", "Tilt the phone to roll to the flag.", PK_REMOTE,
  .start = start, .step = step, .draw = draw, .bot = bot
};
