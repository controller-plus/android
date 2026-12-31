// Boom Buddy. The mole runs along the middle of each path. The snails do too.
#include "../pocket.h"

enum { COLS = 12, ROWS = 7, N = COLS * ROWS, HOME = 2 * COLS + 2,
       MAX_SNAILS = 6, POPS = 14, FUSE = 120, GLOW = 60, FIRE = 18, SWARM = 3600 };
enum { EAST, SOUTH, WEST, NORTH, STILL };
enum { PATH, ROCK, BOX };
enum { BARE, FLAME, EXTRA, BOOT, GEM, SUN };
enum { GARDEN, BEACH, YARD };
static const int dx[] = {1, 0, -1, 0}, dy[] = {0, 1, 0, -1};
static const int arrows[] = {PK_RIGHT, PK_DOWN, PK_LEFT, PK_UP, 0};

typedef struct { float x, y; } Pos;
typedef struct {
  Pos p;
  int dir, left, live, alert, chase, near, slide;
} Snail;
typedef struct {
  int cell, time, reach;
  uint8_t ray[N];
} Bomb;
typedef struct { int x, y, points, color, life; } Pop;
typedef struct {
  uint8_t tile[N], loot[N], flame[N], links[N], warning[N];
  int level, door, left, clock, age, hunt, theme, opened;
  Snail snail[MAX_SNAILS];
  Bomb bomb[2];
  Pos mole, bees;
  int hearts, range, capacity, boots, face, walking, stride;
  int safe, hurt, squat, plant, turn, buffer, stop, dive, hit, streak, combo;
  int nextPop, botDir;
  Pop pop[POPS];
} Game;
static Game g;

static int smaller(int a, int b) { return a < b ? a : b; }
static int cx(int i) { return 8 + (i % COLS) * 16; }
static int cy(int i) { return 23 + (i / COLS) * 16; }
static Pos center(int i) { return (Pos){(float)cx(i), (float)cy(i)}; }
static int cell(Pos p) { return ((int)p.y - 15) / 16 * COLS + (int)p.x / 16; }
static int aligned(Pos p) { int i = cell(p); return p.x == cx(i) && p.y == cy(i); }
static float distance2(Pos a, Pos b) {
  float x = a.x - b.x, y = a.y - b.y;
  return x*x + y*y;
}
static int next(int i, int d) {
  int x = i % COLS + dx[d], y = i / COLS + dy[d];
  return x < 0 || y < 0 || x >= COLS || y >= ROWS ? -1 : y * COLS + x;
}
static int open_path(int i) { return i >= 0 && g.tile[i] == PATH; }

// One flood also gives a first turn for each reachable destination.
static void paths(int from, int *dist, int *first, const uint8_t *avoid) {
  int queue[N], end = 1;
  queue[0] = from;
  for (int i = 0; i < N; ++i) dist[i] = N;
  dist[from] = 0;
  if (first) first[from] = STILL;
  for (int j = 0; j < end; ++j) {
    int i = queue[j];
    for (int d = 0; d < 4; ++d) {
      int k = next(i, d);
      if (!open_path(k) || dist[k] != N || (avoid && avoid[k])) continue;
      queue[end++] = k;
      dist[k] = dist[i] + 1;
      if (first) first[k] = i == from ? d : first[i];
    }
  }
}

// Keep every path connected, with a free face on every crate. Removing any
// subset of crates then preserves reachability, including the way to the hatch.
static int connected(void) {
  int dist[N];
  paths(HOME, dist, 0, 0);
  for (int i = 0; i < N; ++i) {
    if (g.tile[i] == PATH && dist[i] == N) return 0;
    if (g.tile[i] != BOX) continue;
    int sides = 0;
    for (int d = 0; d < 4; ++d) sides += open_path(next(i, d));
    if (!sides) return 0;
  }
  return 1;
}

static void garden(void) {
  // A bomb at home can catch the first snail. Leave two ways around
  // a corner, so even the longest cross can be escaped on foot.
  int spawn[] = {30, 55, 46, 8, 75, 82};
  int dir[] = {WEST, WEST, NORTH, EAST, EAST, WEST};
  if (g.level) {
    spawn[0] += pk_range(0, 3);
    spawn[1] += pk_range(-1, 1);
    spawn[2] += pk_chance(.5f) ? COLS : 0;
    spawn[3] -= pk_range(0, 3);
    spawn[4] += pk_range(0, 2);
    spawn[5] -= pk_range(0, 2);
  }
  uint8_t reserved[N] = {0};
  int bag[N], count = 0;
  g.theme = g.level % 3;
  g.clock = g.opened = 0;
  g.hunt = g.age < 1200 ? 1200 - g.age : 360;
  if (g.hunt < 240) g.hunt = 240;
  g.door = 52 + pk_range(0, 4);
  g.left = smaller(3 + g.level, MAX_SNAILS);
  g.mole = center(HOME);
  g.face = g.stride = g.walking = g.plant = g.buffer = 0;
  g.botDir = g.turn = STILL;
  g.hurt = g.hit = g.streak = g.combo = 0;
  g.squat = 9;
  g.bees = (Pos){-16, 0};
  for (int i = 0; i < POPS; ++i) g.pop[i].life = 0;
  for (int i = 0; i < 2; ++i) g.bomb[i] = (Bomb){0};
  for (int i = 0; i < N; ++i) {
    int x = i % COLS, y = i / COLS;
    g.tile[i] = (y & 1) && (x & 1) && x < 11 ? ROCK : PATH;
    g.flame[i] = g.warning[i] = g.links[i] = g.loot[i] = 0;
    reserved[i] = (y == 2 && i <= spawn[0]) || (y == 4 && x >= 1 && x <= 5)
                  || (x == 10 && y >= 3 && y <= 5) || i == HOME + COLS
                  || i == 12 || i == g.door;
  }
  g.tile[HOME - COLS] = g.tile[34] = BOX;
  g.loot[HOME - COLS] = g.range < 4 ? FLAME : GEM;
  g.loot[34] = g.capacity < 2 ? EXTRA : GEM;
  for (int j = 0; j < MAX_SNAILS; ++j) {
    int i = spawn[j];
    g.snail[j] = (Snail){.p = center(i), .dir = dir[j], .left = dir[j] == WEST, .live = j < g.left};
    if (j < g.left) reserved[i] = reserved[next(i, dir[j])] = 1;
  }
  for (int i = 0; i < N; ++i) if (!reserved[i] && open_path(i)) bag[count++] = i;
  int boxes = 0;
  while (count && boxes < 11 + smaller(g.level, 5)) {
    int j = pk_range(0, count-1), i = bag[j];
    bag[j] = bag[--count];
    g.tile[i] = BOX;
    if (!connected()) { g.tile[i] = PATH; continue; }
    g.loot[i] = boxes == 0 ? BOOT : boxes == 1 ? EXTRA : boxes == 2 ? GEM :
                pk_chance(.46f) ? pk_range(FLAME, GEM) : BARE;
    ++boxes;
  }
  pk_bits_clear();
}

static void start(void) {
  g = (Game){.hearts = 3, .range = 2, .capacity = 1};
  garden();
}

static void points(Pos p, int n, int color) {
  if (n > 0) pk_add(n);
  int x = pk_round(p.x), y = pk_round(p.y);
  // Leave room for the player's face, including on the top path.
  if (pk_absf(g.mole.x-x) < 18 && pk_absf(g.mole.y-y) < 24) {
    if (g.mole.y >= 46 && g.mole.y <= y+8) y = pk_round(g.mole.y)-14;
    else x = pk_round(g.mole.x)+(g.mole.x < 96 ? 20 : -20);
  }
  g.pop[g.nextPop] = (Pop){x, y, n, color, 42};
  g.nextPop = (g.nextPop + 1) % POPS;
}

static void hurt(void) {
  if (g.safe) return;
  --g.hearts;
  g.safe = 120;
  g.hurt = 29;
  g.stop = 4;
  g.combo = g.streak = 0;
  points(g.mole, -1, CREAM);
  pk_burst(g.mole.x, g.mole.y, 16, 1.4f, RED, GOLD);
  pk_sound(S_HURT);
  pk_buzz(PK_HEAVY);
}

// Never overshoot a junction, even with both boots.
static void advance(Pos *p, int d, float speed) {
  int i = cell(*p);
  if (dx[d]) {
    float x = (float)cx(i);
    if ((x - p->x) * dx[d] <= 0) x += 16 * dx[d];
    p->x = pk_toward(p->x, x, speed);
  } else {
    float y = (float)cy(i);
    if ((y - p->y) * dy[d] <= 0) y += 16 * dy[d];
    p->y = pk_toward(p->y, y, speed);
  }
}

// If the desired path is just to one side, follow the rim into its mouth.
// A diagonal lets the thumb keep moving while waiting for a turn.
static int steer(int d, int assist) {
  if (d == STILL) return STILL;
  int i = cell(g.mole);
  float cross = dx[d] ? g.mole.y - cy(i) : g.mole.x - cx(i);
  if (!cross) return !aligned(g.mole) || open_path(next(i,d)) ? d : STILL;
  if (!assist) return STILL;
  int back = dx[d] ? (cross > 0 ? NORTH : SOUTH) : (cross > 0 ? WEST : EAST);
  if (open_path(next(i,d))) return back;
  int k = next(i, back ^ 2);
  if (pk_absf(cross) >= 3 && open_path(k) && open_path(next(k,d))) return back ^ 2;
  return STILL;
}

static void walk(uint32_t keys) {
  int a = STILL, b = STILL;
  if (!!(keys & PK_RIGHT) != !!(keys & PK_LEFT)) a = keys & PK_RIGHT ? EAST : WEST;
  if (!!(keys & PK_UP) != !!(keys & PK_DOWN)) b = keys & PK_UP ? NORTH : SOUTH;
  if (a == STILL || b == g.turn) { int t = a; a = b; b = t; }
  if (g.buffer && (a == STILL || (g.turn != a && g.turn != b))) {
    b = a; a = g.turn;
  }
  int d = steer(a, b == STILL);
  if (d == STILL) d = steer(b, 1);
  if (d == g.turn) g.buffer = 0;
  else if (g.buffer) --g.buffer;
  g.walking = d != STILL;
  if (!g.walking) return;
  if (dx[d]) g.face = d == WEST;
  advance(&g.mole, d, 1 + g.boots * .2f);
  if (++g.stride % 9 == 0)
    pk_puff(g.mole.x - dx[d]*4, g.mole.y + 6 - dy[d]*3, 2, LCD0);
}

// Each fiery tile knows which neighbours it joins. A crate ends an arm,
// even when two arms break that crate on the same tick.
static void trace(Bomb *b) {
  for (int i = 0; i < N; ++i) b->ray[i] = 0;
  b->ray[b->cell] = 16;
  for (int d = 0; d < 4; ++d) {
    int i = b->cell;
    for (int n = 0; n < b->reach; ++n) {
      int k = next(i, d);
      if (k < 0 || g.tile[k] == ROCK) break;
      b->ray[i] |= 1 << d;
      b->ray[k] |= 1 << (d ^ 2);
      if (g.tile[k] == BOX) break;
      i = k;
    }
  }
}

static void preview(void) {
  // An earlier blast can open a path. Lock each cross once the warning starts.
  for (int j = 0; j < 2; ++j) if (g.bomb[j].time > GLOW) trace(&g.bomb[j]);
  Bomb *a = &g.bomb[0], *b = &g.bomb[1];
  if (a->time && b->time) {
    if (a->time > b->time) { Bomb *t = a; a = b; b = t; }
    // A bomb dropped into an already glowing cross still gives the
    // player one second of warning on the newly threatened paths.
    if (a->ray[b->cell] && b->time > GLOW)
      b->time = a->time < GLOW ? GLOW : a->time;
  }
  for (int i = 0; i < N; ++i) {
    int t = 0;
    for (int j = 0; j < 2; ++j) {
      Bomb *u = &g.bomb[j];
      if (u->time && u->ray[i] && (!t || t > u->time)) t = u->time;
    }
    g.warning[i] = t;
  }
}

static int vacant(int i) {
  if (g.flame[i]) return -1;
  int slot = -1;
  for (int j = 0; j < g.capacity; ++j) {
    if (!g.bomb[j].time) slot = j;
    else if (g.bomb[j].cell == i) return -1;
  }
  return slot;
}

static void place(void) {
  int i = cell(g.mole), j = vacant(i);
  if (j < 0) { --g.plant; return; }
  g.bomb[j] = (Bomb){.cell = i, .reach = g.range, .time = FUSE};
  g.plant = 0;
  g.squat = 8;
  pk_puff(cx(i), cy(i)+5, 5, LCD0);
  pk_sound(S_BOUNCE);
  pk_buzz(PK_LIGHT);
}

// Only the hot core hurts. Between two tiles keep their connecting strip
// hot as well, so there's no invisible safe spot in a continuous flame.
static int in_fire(Pos p) {
  int i = cell(p);
  if (g.flame[i] <= 4) return 0;
  float x = p.x-cx(i), y = p.y-cy(i);
  if (x*x+y*y < 36) return 1;
  int links = g.links[i];
  return (pk_absf(x) < 4 && (links & (1 << (y < 0 ? NORTH : SOUTH)))) ||
         (pk_absf(y) < 4 && (links & (1 << (x < 0 ? WEST : EAST))));
}

static int detonate(const Bomb *b) {
  int near = 0;
  for (int i = 0; i < N; ++i) if (b->ray[i]) {
    g.links[i] = b->ray[i] | (g.flame[i] == FIRE ? g.links[i] : 0);
    g.flame[i] = FIRE;
    if (distance2(g.mole, center(i)) < 15*15) near = 1;
    if (g.tile[i] == BOX) {
      g.tile[i] = PATH;
      pk_burst(cx(i), cy(i), 10, 1.45f, BROWN, SKIN);
      points(center(i), 10, CREAM);
    }
  }
  g.stop = 2;
  pk_burst(cx(b->cell), cy(b->cell), 12, 1.3f, GOLD, ORANGE);
  pk_sound(S_BOOM);
  pk_buzz(PK_MEDIUM);
  return near;
}

static void fuses(void) {
  int burning = 0, active = 0, near = 0;
  for (int i = 0; i < N; ++i) if (g.flame[i] && --g.flame[i]) burning = 1;
  if (!burning) g.hit = 0;
  for (int j = 0; j < 2; ++j) {
    Bomb *b = &g.bomb[j];
    if (!b->time) continue;
    active = 1;
    if (--b->time == 0) near |= detonate(b);
    else if (b->time == 60 || b->time == 30 || b->time == 12) pk_sound(S_TICK);
  }
  if (g.plant) { place(); active = 1; }
  if (active) preview();
  if (in_fire(g.mole)) hurt();
  else if (near && !g.safe) {
    points(g.mole, 25, AQUA);
    pk_sound(S_COIN);
  }
}

static void take(int i) {
  int kind = g.loot[i], score = 50;
  g.loot[i] = BARE;
  if (kind == FLAME && g.range < 4) ++g.range;
  else if (kind == EXTRA && g.capacity < 2) ++g.capacity;
  else if (kind == BOOT && g.boots < 2) ++g.boots;
  else score = kind == SUN ? 300 : 100;
  points(center(i), score, kind == SUN ? GOLD : AQUA);
  g.squat = 6;
  pk_burst(cx(i), cy(i), 9, 1.1f, kind == SUN ? GOLD : AQUA, CREAM);
  pk_sound(score > 50 ? S_GEM : S_POWER);
  pk_buzz(PK_LIGHT);
}

static void shell(Snail *s) {
  s->live = 0;
  --g.left;
  ++g.hit;
  // Four seconds to keep a streak. Catching two in the very same
  // explosion doubles the second one's value again.
  g.combo = smaller(g.combo+1, MAX_SNAILS);
  int value = g.combo * (g.hit > 1 ? 200 : 100);
  g.streak = 240;
  if (g.stop < 3) g.stop = 3;
  points(s->p, value, g.hit > 1 ? GOLD : CREAM);
  pk_burst(s->p.x, s->p.y, 15, 1.65f, RED, CREAM);
  pk_sound(g.hit == 1 ? S_HIT : S_GEM);
  pk_buzz(PK_MEDIUM);
  int i = cell(s->p);
  if (g.age >= 45*60 && !g.loot[i] && i != g.door) g.loot[i] = SUN;
  if (!g.left) {
    g.opened = 1;
    pk_burst(cx(g.door), cy(g.door), 15, 1.3f, CREAM, GOLD);
    pk_sound(S_WIN);
  }
}

static void hunt(void) {
  // At first just one snail rears up to give chase. Late in a run a
  // second one can answer it. Give both a full beat to show their intent.
  int count = g.age >= 80*60 ? 2 : 1;
  for (int j = 0, k = pk_range(0, MAX_SNAILS-1); j < MAX_SNAILS && count; ++j) {
    Snail *s = &g.snail[(j+k) % MAX_SNAILS];
    if (s->live && !s->chase && !s->alert) { s->alert = 51; --count; }
  }
  g.hunt = 435 - smaller(120, 20 * g.level);
  pk_sound(S_SHOOT);
}

static void crawl(Snail *s) {
  if (s->alert) {
    if (!--s->alert) s->chase = 165;
    return;
  }
  if (aligned(s->p)) {
    int i = cell(s->p);
    if (s->chase) {
      int dist[N], first[N];
      paths(i, dist, first, 0);
      int target = cell(g.mole);
      if (target != i && dist[target] < N) s->dir = first[target];
    }
    if (!open_path(next(i, s->dir))) {
      int turn = s->dir ^ 2;
      if (!open_path(next(i, turn))) turn = open_path(next(i, EAST)) ? EAST :
        open_path(next(i, WEST)) ? WEST : open_path(next(i, NORTH)) ? NORTH : SOUTH;
      s->dir = turn;
    }
    if (dx[s->dir]) s->left = s->dir == WEST;
  }
  float speed = .25f + smaller(g.level, 6) * .027f;
  if (s->chase) { --s->chase; speed += .24f; }
  advance(&s->p, s->dir, speed);
  ++s->slide;
}

static void snails(void) {
  if (g.left && --g.hunt <= 0) hunt();
  for (int j = 0; j < MAX_SNAILS; ++j) {
    Snail *s = &g.snail[j];
    if (!s->live) continue;
    crawl(s);
    if (g.flame[cell(s->p)] > 4) { shell(s); continue; }
    float rr = distance2(s->p, g.mole);
    if (rr < 9*9) { hurt(); s->near = 0; }
    else if (rr < 13*13 && !g.safe) s->near = 1;
    else if (rr > 18*18 && s->near) {
      s->near = 0;
      if (!g.safe) {
        points(s->p, 15, AQUA);
        pk_sound(S_MOVE);
        pk_buzz(PK_LIGHT);
      }
    }
  }
}

static void bees(void) {
  if (g.clock == SWARM-150) {
    g.bees = (Pos){g.mole.x < 96 ? 184 : 8, g.mole.y < 71 ? 115 : 25};
    pk_sound(S_SHOOT);
    pk_buzz(PK_LIGHT);
  }
  if (g.clock < SWARM) return;
  float r = pk_sqrt(distance2(g.bees, g.mole));
  if (r < 9) hurt();
  if (r > 1) {
    float speed = pk_minf(.79f, .46f + (g.clock-SWARM)*.00015f);
    g.bees.x += (g.mole.x - g.bees.x) * speed / r;
    g.bees.y += (g.mole.y - g.bees.y) * speed / r;
  }
}

static void step(const PkPad *p) {
  if (p->pressed & PK_A) g.plant = 6;
  for (int d = 0; d < 4; ++d) if (p->pressed & arrows[d]) {
    g.turn = d;
    g.buffer = 6;
  }
  if (g.stop) { --g.stop; return; }
  pk_bits_step();
  for (int i = 0; i < POPS; ++i) if (g.pop[i].life) --g.pop[i].life;
  if (!g.hearts) {
    if (--g.hurt <= 11) pk_over();
    return;
  }
  ++g.age;
  if (g.dive) {
    if (!--g.dive) { ++g.level; garden(); }
    return;
  }
  ++g.clock;
  if (g.safe) --g.safe;
  if (g.hurt && --g.hurt == 10) {
    g.squat = 6;
    pk_puff(g.mole.x, g.mole.y+6, 5, LCD0);
  }
  if (g.squat) --g.squat;
  if (g.streak && !--g.streak) g.combo = 0;
  if (g.opened) ++g.opened;
  walk(p->keys);
  fuses();
  snails();
  bees();
  if (!g.hearts) { g.stop = 4; return; }
  for (int i = 0; i < N; ++i)
    if (g.loot[i] && !g.flame[i] && g.tile[i] == PATH && distance2(g.mole, center(i)) < 13*13)
      take(i);
  if (g.opened > 14 && distance2(g.mole, center(g.door)) < 10*10) {
    g.dive = 37;
    g.mole = center(g.door);
    points(g.mole, 250, GOLD);
    pk_burst(g.mole.x, g.mole.y, 16, 1.55f, GOLD, CREAM);
    pk_sound(S_WHOOSH);
    pk_buzz(PK_MEDIUM);
  }
}

// The lamp, nose and boots bounce on different beats.
static const char *const helmet[] = {
  ".....5555555.......",
  "...55wwyyyyy55.....",
  "..5wwyyyy555555....",
  "..5wyyyy5bwwwab5...",
  ".5yyyyyo5bwwwab5...",
  "5ooooooo5naaaab5...",
  "5wyyyyyyy555555o55.",
  ".55555555555555555.",
  ".5kk55ww555ww55....",
  ".5k555ww555ww55555.",
  ".55k55555www55wpp5.",
  ".5kk55sswwww5pppp5.",
  "..555ssss55555pp5..",
  ".....5555ww55.55..."
};
static const char *const rest[] = {
  "....55rrrrrrrdd5..",
  "...5rr5drrrrdd5...",
  "..5rd5baabbab55...",
  ".5dd55ws5bb5ww5...",
  "..55.5ss5nn5ss5...",
  ".....55kk55kk55...",
  "....5ssk5.5kss5...",
  "....5555...5555..."
};
static const char *const push[] = {
  ".55555rrrrrrrd55..",
  "5rrrdd5drrrrdd5...",
  "5dd555ababba5555..",
  ".55ws5nbbbb55ww5..",
  "..5ss5nnnnb55ss5..",
  "..555kk555kkk555..",
  ".5ssk55..5sssk5...",
  "..555.....5555...."
};
static const char *const tuck[] = {
  "....55rrrrrrrd55..",
  "..55rr5drrrrdd5...",
  ".5rrd5ba55bab55...",
  "5dd55nb5ww5b5w5...",
  ".55.5nn5ss5n555...",
  "....5kk55555......",
  ".....55ksss5......",
  ".......5555......."
};
static const char *const kick[] = {
  "..5555rrrrrrrdd5..",
  ".5rrdd5drrrrdd5...",
  "5ddd5babbba55b5...",
  ".5555nbbbb5wws5...",
  "..5s5nnnnn5sss55..",
  "...55kk55555ksk5..",
  "...5ss5....5sss5..",
  "....55......555..."
};
static const char *const ouch[] = {
  "5ww55rrrrrrrd55ww5",
  "5ss5r5drrrrdd5sss5",
  ".55r5bbbaaaab5555.",
  "..555nbbbwwbn5....",
  "....5nnnnnnbn5....",
  "...5ssk5555kss5...",
  "...5ss5....5ss5...",
  "....55......55...."
};
static const char *const shellArt[] = {
  "...55555...",
  "..5wsrrr5..",
  ".5wrrddrr5.",
  "5srrdrrdrd5",
  "5rrdrsrrdd5",
  "5rrdrddrrd5",
  "5rrdrrrdrd5",
  ".5rrdddrd5.",
  "..5rrrrd5..",
  "...55555..."
};
static const char *const footA[] = {
  "..........5psppp5.",
  "...55555555ppppp5.",
  ".55pppppppppp5555.",
  "5sppppppppppppp5..",
  ".5sssssssspppd5...",
  "..555555555555...."
};
static const char *const footB[] = {
  "..........5psppp5.",
  "....5555555ppppp5.",
  "..55ppppppppp5555.",
  ".5ppppssppppppp5..",
  "..5sssppsssspd5...",
  "...55555555555...."
};
static const char *const stalks[] = {
  ".555......",
  "5www5.555.",
  "5ww555www5",
  "5ww555ww55",
  ".555.5ww55",
  ".5p5..555.",
  ".5p555p5..",
  ".5ppppp5..",
  ".5ppppp5.."
};
static const char *const blink[] = {
  "..........",
  "..........",
  ".555......",
  "5sss5.555.",
  ".555.5sss5",
  ".5p5..555.",
  ".5p555p5..",
  ".5ppppp5..",
  ".5ppppp5.."
};
static const char *const bee[] = {
  "..55.55..",
  ".5ww5aw5.",
  "..55555..",
  ".5y5yyw5.",
  "55y5yy55.",
  ".5o5oo55.",
  "..55555.."
};
static const char *const grassBase[] = {
  "..0..............00.....",
  ".02.0...........021.0...",
  ".2202............2202...",
  "..22222222222222222220..",
  ".022232222222222332222..",
  ".222233333333333332232..",
  "..22333333333333333322..",
  ".022223333333333333221..",
  "..2212222233333222222...",
  "...1..22221122222212....",
  ".............22........."
};
static const char *const tuft[] = {
  "...00....",
  ".0.02.00.",
  ".212212..",
  "..2222...",
  ".0.22.00."
};
static const char *const shrub[] = {
  "....333....",
  ".3330103...",
  "3011111233.",
  "31112221003",
  "32223321113",
  "43332212223",
  "32210113334",
  ".331122323.",
  "..33333.3.."
};
static const char *const sideWave[] = {
  "baaw1...",
  "baw10...",
  "baw1....",
  "aaw1....",
  "aaw1....",
  "baaw1...",
  "bbaaw1..",
  "baaw10..",
  "baw1....",
  "abw1....",
  "aw1.....",
  "aw1.....",
  "aaw1....",
  "baaw1...",
  "bbaaw1..",
  "bbaaw1.."
};
static const char *const sand[] = {
  "..111111......",
  "11.00000111...",
  ".........0011.",
  "..11......1...",
  ".....1111....."
};
static const char *const light[] = {
  ".....wwwww.....",
  ".....0www0.....",
  ".....0wyw0.....",
  "....00www00....",
  "....0wwwww0....",
  "....0wwwww0....",
  "....0wywyw0....",
  "...00wwwww00...",
  "...0wwwwwww0...",
  "...0wwwwwww0...",
  "..0wwwwwwwww0..",
  "..0wwwwwwwww0..",
  "..0wwwwwwwww0..",
  ".0wwwwwwwwwww0.",
  ".0wwwwwwwwwww0.",
  "0wwwwwwwwwwwww0"
};
static const char *const pillarBeach[] = {
  "....44444444....",
  "..440000000044..",
  ".40000000000124.",
  ".40110111110124.",
  "4011111111112224",
  "4011111111112224",
  "4111111111222224",
  ".42222222222334.",
  "..433333333334..",
  "..401111122224..",
  ".40111112222334.",
  ".41211222223334.",
  ".42222222333344.",
  "4000000000000224",
  "4122222222222334",
  "4233333333333444",
  ".44444444444444."
};
static const char *const pillar[] = {
  "..444444444444..",
  ".40000000000004.",
  "4011111111111124",
  "4010000000011124",
  "4010111111111224",
  "4010111111111224",
  "4011111111121224",
  "4011111111112234",
  "4112222222222334",
  ".43333333333334.",
  ".42222222322234.",
  ".41222222322234.",
  ".42222222323334.",
  ".43333333433344.",
  "4222222222222334",
  "4333333333333444",
  ".44444444444444."
};
static const char *const ivy[] = {
  "..30..00...",
  ".300g30g3..",
  "30gg3gg33..",
  "3gg33133g3.",
  ".33g3...33.",
  ".0g3.......",
  ".3g3.......",
  "..3........"
};
static const char *const turret[] = {
  ".4444.4444.4444.",
  "4000040000400004",
  "4011240112401124",
  "4333343333433334",
  "4233323333233344",
  "4000000000000024",
  ".43333333333344.",
  ".41222222222234.",
  ".42222555522234.",
  ".43332544523334.",
  ".42222533522234.",
  ".43322255222334.",
  ".43333222333334.",
  "4022222222222334",
  "4333333333333444",
  ".44444444444444."
};
static const char *const crate[] = {
  ".4444444444444.",
  "4wssssssssssss4",
  "4s11111111111k4",
  "4kkkkkkkkkkkkk4",
  "4wsssssssssssk4",
  "4skssk4kk4kssk4",
  "4skkssk4kkssk44",
  "4sk4kssk4ssk4k4",
  "4skk4kssssk4kk4",
  "4sk4kksssk4kkk4",
  "4skk4ss4ssk4kk4",
  "4sk4ssk4kssk4k4",
  "4skssk4kkksskk4",
  "4skssssssssksk4",
  "4kkkkkkkkkkkkk4",
  ".4444444444444."
};
static const char *const hatch[] = {
  ".4444444444444.",
  "422222222222224",
  "423333333333324",
  "423243243243324",
  "423243243243324",
  "422234444432224",
  "433340000043334",
  "423243444343324",
  "423244444443324",
  "423243243243324",
  "422333333333224",
  ".4444444444444."
};
static const char *const stairs[] = {
  ".5555555555555.",
  "5wyyyyyyyyyyyo5",
  "5y55555555555o5",
  "5y5kkk5555555o5",
  "5y55555555555o5",
  "5y5oooooo5555o5",
  "5y55555555555o5",
  "5y5yyyyyyyy55o5",
  "5y5kkkkkkkkk5o5",
  "5y5wwwwwwwww5o5",
  "5oyyyyyyyyyyoo5",
  ".5555555555555."
};
static const char *const arrowDown[] = {
  "..55555..",
  "..5wyy5..",
  "555wyy555",
  "5wyyyyyo5",
  ".5yyyyo5.",
  "..5yyo5..",
  "...5o5...",
  "....5...."
};
static const char *const hedge[] = {
  "44544443333344444433333344444544",
  "33344332222333344332222333344333",
  "22333220012223333221101222332222",
  "00232201112202232201211200222100",
  "11222011222011222111222011220111",
  "22322112223311221222233022221122",
  "23.2233333.3332222333.3333322233",
  "3....22.......2222.........23..."
};
static const char *const flower[] = {
  "...ww....",
  "..wyyw...",
  "..wyyw.0.",
  "0..ww.0g3",
  "3gg3.3g3.",
  ".33g3g3..",
  "...233..."
};
static const char *const grass[] = {
  "...0....",
  "0..2..0.",
  ".2.2.2..",
  "..222...",
  ".11111.."
};
static const char *const ripple[] = {
  "22223333322222223333322222333332",
  "bbbbbb33bbbbaabbb3bb33bbbbbb33bb",
  "aabbbbbaaaabbaaaabbbbbbaabbaabbb",
  "wwaaaawwwaaaaaaaawwwaaawwaaawwaa",
  "00wwww110wwwwwwww100www10www11ww",
  "00011100001111111000010000100001"
};
static const char *const conch[] = {
  "..23332..",
  ".3001003.",
  "301010103",
  "301111103",
  ".3211123.",
  "..32223..",
  "...333..."
};
static const char *const rampart[] = {
  "44444444444444444444444444444444",
  "22222223222222232222222322222223",
  "33333334333333343333333433333334",
  "00000000000000000000000000000000",
  "33343333333433333334333333343333"
};
static const char *const banner[] = {
  "555555555",
  "5ayyyyyn5",
  "5abbabnn5",
  "5abbybnn5",
  "5abyyybn5",
  "5bbbybbn5",
  ".5bbbbn5.",
  "..5bbn5..",
  "...5n5...",
  "....5...."
};

static const char *const bombArt[] = {
  "......555.....",
  ".....5oyo5....",
  "....5555555...",
  "..55nbnnnn55..",
  ".5bawwnnnnnn5.",
  ".5awnnnnnnnn5.",
  "5bwnnnnnnnnn55",
  "5bnnnnnnnnn555",
  "5nnnnnnnnnn555",
  "5nnnnnnnnn5555",
  ".5nnnnnn55555.",
  ".55nnn5555555.",
  "..5555555555..",
  "....555555...."
};
static const char *const gem[] = {
  "..5555555..",
  ".5wwwaaab5.",
  "5wawaaabab5",
  "5wwwwwwwwb5",
  ".5abawabb5.",
  "..5baaab5..",
  "...5bab5...",
  "....5b5....",
  ".....5....."
};
static const char *const sunGem[] = {
  "..5555555..",
  ".5wwwyyyo5.",
  "5wywyyyoyo5",
  "5wwwwwwwwo5",
  ".5yoywyoo5.",
  "..5oyyyo5..",
  "...5oyo5...",
  "....5o5....",
  ".....5....."
};
static const char *const extra[] = {
  "....555.55.",
  "...5yy555..",
  "..5555555..",
  ".5wwnnann5.",
  "5wwnnnannn5",
  "5nnnaaaaay5",
  "5nnnnnann55",
  ".5nnnnan55.",
  "..5555555.."
};
static const char *const flameUp[] = {
  ".....5.....",
  "....5y5....",
  "....5yo5...",
  "..55wyyo5..",
  ".5oywwyo55.",
  ".5oywwyooy5",
  "5oyywwwyyo5",
  "5oywwwwwyo5",
  ".5oywwwyo5.",
  "..5555555.."
};
static const char *const boot[] = {
  "....55555..",
  ".555waaab5.",
  "5www5bbb5..",
  ".5aww5ab5..",
  "..5555ab55.",
  "...5aabwww5",
  "...5bbbaaa5",
  "...5yyoyyy5",
  "....555555."
};
static const char *const blast[] = {
  ".....rrrrrr.....",
  "...rroooooorr...",
  "..royyyyyyyyor..",
  ".royywwwwwwyyor.",
  ".roywwwwwwwwyor.",
  "roywwwwwwwwwwyor",
  "roywwwwwwwwwwyor",
  "roywwwwwwwwwwyor",
  "roywwwwwwwwwwyor",
  "roywwwwwwwwwwyor",
  "roywwwwwwwwwwyor",
  ".roywwwwwwwwyor.",
  ".royywwwwwwyyor.",
  "..royyyyyyyyor..",
  "...rroooooorr...",
  ".....rrrrrr....."
};
static const char *const spark[] = {
  "...y...",
  ".o.w.o.",
  "..ywy..",
  "ywwwwwy",
  "..ywy..",
  ".o.w.o.",
  "...y..."
};
static const char *const bombIcon[] = {
  "....55.",
  "...5.y5",
  "..555..",
  ".5wnn5.",
  "5wnnnn5",
  "5nnnn55",
  ".55555."
};
static const char *const fireIcon[] = {
  "...5...",
  "..5y5..",
  ".5ywo5.",
  "55ywy55",
  "5oywyo5",
  ".5oyo5.",
  "..555.."
};
static const char *const bootIcon[] = {
  "55555..",
  "5waa5..",
  "55ab5..",
  ".5bb55.",
  ".5bbba5",
  ".5yyyy5",
  ".55555."
};
static const char *const flag[] = {
  "5555555",
  "5wyyyo5",
  "5yyo55.",
  "55555..",
  "5......",
  "5......",
  "5......"
};

static void star(int x, int y, int color) {
  pk_box(x-1,y,3,1,color);
  pk_box(x,y-1,1,3,color);
}
static void shadow(int x, int y, int r) {
  pk_box(x-r,y-1,2*r,2,LCD2);
  pk_box(x-r+2,y,2*r-4,2,LCD3);
}

static void ground(void) {
  // Shallow scallops on the outside, quieter marks through the walking lanes.
  int beach = g.theme == BEACH, yard = g.theme == YARD;
  pk_clear(beach ? LCD0 : LCD1);
  for (int i = 0; i < N; ++i) {
    int x = cx(i), y = cy(i);
    if (yard) {
      pk_box(x-8,y-8,16,1,LCD2);
      pk_box(x-8,y-8,1,16,LCD2);
      pk_box(x-6,y-7,11,1,LCD0);
      pk_box(x-7,y-6,1,5,LCD0);
      pk_dot(x+7,y+7,LCD2);
    } else if (beach) {
      if ((i+i/COLS)%4 == 1) pk_art(PK_ART(sand),x-6,y-2,i%2);
      if (i%3) pk_dot(x+4,y-3,LCD1);
      if (i%5 == 1) pk_box(x,y,2,1,LCD1);
    } else {
      int u = x + (i*7 % 9) - 4, v = y + (i*13 % 7) - 3;
      if (i%5 == 0 || i%7 == 1) pk_art(PK_ART(grass),u-3,v-1,0);
      else if (i%4) {
        pk_box(u-1,v,3,1,LCD0);
        pk_dot(u+3,v-2,LCD0);
      }
    }
  }
  for (int x = 0; x < PK_W; x += 32) {
    PkArt edge = beach ? PK_ART(ripple) : yard ? PK_ART(rampart) : PK_ART(hedge);
    pk_art(edge,x,11,0);
    pk_art(edge,x,123,PK_FLIP_Y | PK_FLIP_X);
    if (yard && x%64 == 0) pk_art(PK_ART(banner),x+20,11,0);
  }
  if (!yard) {
    for (int i = 0; i < 7; ++i) {
      int y = 15+i*16;
      if (beach) {
        int lap = pk_round(pk_sin(g.age*.037f+i)*1.2f);
        pk_art(PK_ART(sideWave),-1+lap,y,0);
        pk_art(PK_ART(sideWave),185+lap,y,PK_FLIP_X|PK_FLIP_Y);
      } else {
        pk_box(0,y,2,16,LCD2);
        pk_box(190,y,2,16,LCD2);
        pk_art(PK_ART(shrub),-6-(i%3),y+1,0);
        pk_art(PK_ART(shrub),187+(i%2),y+6,PK_FLIP_X);
      }
    }
    static const int patch[] = {0, 5, 11, 24, 47, 60, 75, 81};
    for (int j = 0; j < 8; ++j) {
      int i = patch[j], x = cx(i), y = cy(i);
      if (i < 12) y -= 5;
      if (i > 71) y += 4;
      if (i % COLS == 0) x -= beach ? 0 : 4;
      if (i % COLS == 11) x += beach ? 0 : 3;
      if (!beach) {
        pk_art(PK_ART(shrub),x-9,y-3,0);
        pk_art(PK_ART(shrub),x+2,y-5,PK_FLIP_X);
      }
      pk_art(beach ? PK_ART(conch) : PK_ART(flower), x-4,y-4,beach ? j%2 : (g.age/38+j)%2);
    }
    if (beach) {
      for (int i = 0; i < 6; ++i) {
        int x = (i*32 + g.age/6)%192;
        pk_box(x,13,4,1,CREAM);
        pk_box(190-x,126,3,1,CREAM);
      }
    }
  }
  if (g.theme == GARDEN) {
    for (int i = 0; i < N; ++i) if (g.tile[i] == ROCK) {
      int x = cx(i), y = cy(i);
      pk_art(PK_ART(grassBase),x-12,y,0);
      if ((i/2+i/COLS)%4 == 1) pk_art(PK_ART(tuft),x+3,y-12,0);
    }
  }
  for (int i = 0; i < N; ++i) {
    int x = cx(i), y = cy(i);
    if (g.tile[i] != PATH) {
      pk_box(x-6,y+6,14,3,LCD2);
      pk_box(x-5,y+7,11,1,LCD3);
    }
    if (g.tile[i] == ROCK) {
      pk_art(yard ? PK_ART(turret) : beach ? PK_ART(pillarBeach) : PK_ART(pillar),x-8,y-9,0);
      if (g.theme == GARDEN) {
        int style = (i/2+i/COLS)%5;
        if (style != 1) pk_art(PK_ART(ivy),x-(style == 4 ? 2 : 9),y-10,style == 4);
        if (style == 2) pk_art(PK_ART(flower),x+1,y+1,(g.age/32+i)%2);
      }
      if (beach && (i/2)%2) pk_art(PK_ART(conch),x-4,y-9,0);
      if (yard && (i/2+i/COLS)%4 == 1) {
        pk_box(x-1,y,2,2,ORANGE);
        pk_dot(x-1,y+1,GOLD);
        pk_dot(x,y+1,(g.age/12+i)%3 ? GOLD : CREAM);
      }
    }
    if (g.tile[i] == BOX) pk_art(PK_ART(crate),x-7,y-9,0);
  }
}

static void door(void) {
  int x = cx(g.door), y = cy(g.door);
  if (g.opened) pk_art(PK_ART(light),x-7,y-21,0);
  pk_art(g.opened ? PK_ART(stairs) : PK_ART(hatch),x-7,y-5,0);
  if (!g.opened) return;
  for (int k = 0; k < 6; ++k) {
    int h = (g.opened/2 + k*11)%25;
    int a = x+(k%2 ? 1 : -1)*(8-h/6);
    pk_box(a,y-h,1,2,k % 2 ? GOLD : CREAM);
  }
  if (!g.dive) pk_art(PK_ART(arrowDown),x-4,y-18-(g.opened/12%2)*2,0);
}

static void treasure(int i) {
  int x = cx(i), y = cy(i), phase = g.age + i*9;
  PkArt a = g.loot[i] == GEM ? PK_ART(gem) : g.loot[i] == EXTRA ? PK_ART(extra) :
            g.loot[i] == BOOT ? PK_ART(boot) : g.loot[i] == SUN ? PK_ART(sunGem) : PK_ART(flameUp);
  shadow(x,y+5,5);
  y -= pk_round(pk_sin(phase*.1f)*1.4f);
  pk_art(a,x-5,y-6,0);
  if (phase%38 < 14) star(x-5,y-5,CREAM);
  else if (phase%38 < 23) star(x+5,y+1,GOLD);
}

static void shimmer(int i) {
  int x = cx(i), y = cy(i), t = g.warning[i];
  int c = t < 22 ? RED : ORANGE, k = (t/9)%2;
  for (int j = 0; j < 4; ++j) {
    int a = j&1 ? 1 : -1, b = j&2 ? 1 : -1;
    int u = x+a*(7-k), v = y+b*(7-k);
    pk_line(u,v,u-a*4,v,c);
    pk_line(u,v,u,v-b*4,c);
    pk_dot(u-a,v-b,CREAM);
  }
  int h = (t + i*3)%16;
  if (h < 8) star(x+2,y-4+h,GOLD);
  else star(x-2,y+3-(h-8),CREAM);
}

static void explosion(int i) {
  int x = cx(i), y = cy(i), t = g.flame[i];
  if (t <= 4) {
    pk_art(PK_ART(spark),x-5,y-4,0);
    pk_dot(x+4,y-3,ORANGE);
    star(x+3,y+3,GOLD);
    return;
  }
  pk_art(PK_ART(blast),x-8,y-8,0);
  for (int d = 0; d < 4; ++d) if (g.links[i] & (1 << d)) {
    for (int r = 6; r >= 3; --r) {
      int c = r == 6 ? RED : r == 5 ? ORANGE : r == 4 ? GOLD : CREAM;
      int w = 8-r;
      if (dx[d]) pk_box(x+(d == WEST ? -8 : r),y-r,w,2*r,c);
      else pk_box(x-r,y+(d == NORTH ? -8 : r),2*r,w,c);
    }
  }
  if ((t/3+i)%2) {
    pk_dot(x-4,y-6,CREAM);
    star(x+4,y+4,GOLD);
  } else star(x-4,y-3,GOLD);
}

static void draw_bomb(const Bomb *b, int held) {
  int x = cx(b->cell), y = cy(b->cell), t = b->time;
  if (held) y += 3;
  else {
    shadow(x,y+6,7);
    if (t > FUSE-8) y -= smaller(FUSE-t, t-FUSE+8)/2;
  }
  if (t < 60 && (t/8)%2) --y;
  pk_art(PK_ART(bombArt),x-7,y-7,0);
  int fx = x+(held ? 7 : 4), fy = y-9;
  pk_line(x+1,y-6,fx,fy,BROWN);
  if (t/4%2) pk_art(PK_ART(spark),fx-3,fy-3,0);
  else star(fx,fy,GOLD);
  if (t <= GLOW) {
    pk_box(x-4,y+1,8,2,RED);
    pk_box(x-2,y+1,4,1,GOLD);
  }
}

static void draw_snail(const Snail *s, int j) {
  int x = pk_round(s->p.x), y = pk_round(s->p.y);
  int flip = s->left, phase = s->slide + j*17;
  int a = phase / (s->chase ? 7 : 13) % 2;
  int up = s->alert && s->alert % 18 > 9 ? 2 : 0;
  shadow(x,y+6,7);
  pk_art(a ? PK_ART(footB) : PK_ART(footA),x-9,y+1-up,flip);
  int eye = x+(flip ? -9 : -1);
  pk_art(PK_ART(shellArt),x+(flip ? -2 : -9),y-6-up+a,flip);
  pk_art(phase%171 > 164 ? PK_ART(blink) : PK_ART(stalks),eye,y-7-up-a,flip);
  if (s->alert) {
    int ty = y < 30 ? y+8 : y-17;
    pk_sign(x-2,ty+1,'!',LCD5);
    pk_sign(x-2,ty,'!',RED);
  }
  if (s->chase) {
    pk_box(eye+flip,y-6-a,3,1,WINE);
    pk_box(eye+5,y-6-a,3,1,WINE);
    pk_box(x+(flip ? 8 : -11),y,4,1,CREAM);
  }
}

static void draw_mole(int onBomb) {
  int x = pk_round(g.mole.x), y = pk_round(g.mole.y);
  int flip = g.face, pain = g.hurt > 10, frame = g.walking ? g.stride/5%4 : -1;
  int bob = g.walking ? frame % 2 : g.age/36%2;
  int feet = y+8;
  if (onBomb && !g.dive) feet -= 3;
  if (g.dive) {
    int n = 37 - g.dive;
    if (n > 22) return;
    feet += n < 12 ? -smaller(n, 12-n) : (n-12)*2;
    bob = 1;
  } else if (pain) {
    feet -= smaller(29-g.hurt, g.hurt-10)/2;
  }
  int head = feet-22+bob+(g.squat ? 2 : 0)+(pain ? 1 : 0);
  if (head < 11) head = 11;
  if (!g.dive) shadow(x,y+7,7);
  PkArt suit = pain || g.dive ? PK_ART(ouch) : frame < 0 ? PK_ART(rest) :
               frame == 0 ? PK_ART(push) : frame == 2 ? PK_ART(kick) : PK_ART(tuck);
  PkArt hat = PK_ART(helmet);
  if (g.dive && g.dive <= 25) {
    hat.h = (int)pk_clamp(y+4-head,0,hat.h);
    suit.h = (int)pk_clamp(y+4-(feet-8),0,suit.h);
  }
  if (g.safe && !pain && !g.dive) {
    int glow = PK_FLASH((g.safe/10)%2 ? AQUA : CREAM) | flip;
    for (int d = 0; d < 4; ++d) {
      pk_art(suit,x-9+dx[d],feet-8+dy[d],glow);
      pk_art(hat,x-9+dx[d],head+dy[d],glow);
    }
  }
  pk_art(suit,x-9,feet-8,flip);
  pk_art(hat,x-9,head,flip);
  if (hat.h > 9 && (g.age%209 > 200 || pain || g.dive)) {
    for (int j = 0; j < 2; ++j) {
      int u = x+(flip ? 2-j*5 : j*5-3);
      pk_box(u,head+8,2,2,LCD5);
      pk_dot(u,head+9-(j && pain),CREAM);
      pk_dot(u+1,head+9-(!j && pain),CREAM);
    }
  }
  if (pain) {
    star(x-9,head+(g.hurt/4)%3,GOLD);
    star(x+8,head+2,CREAM);
  }
  if (g.age%79 < 9 && !g.dive) star(x+(flip ? -3 : 3),head+3,CREAM);
}

static void draw_bees(void) {
  int x = pk_round(g.bees.x), y = pk_round(g.bees.y);
  if (g.clock < SWARM) {
    pk_sign(x-2,y-13,'!',RED);
    pk_art(PK_ART(bee),x-4,y-3+g.age/6%2,0);
    return;
  }
  for (int j = 0; j < 5; ++j) {
    float angle = g.age*.074f + j*1.57f;
    int u = j ? pk_round(8*pk_cos(angle)) : 0, v = j ? pk_round(6*pk_sin(angle)) : 0;
    pk_art(PK_ART(bee),x-4+u,y-3+v+g.age/3%2,g.bees.x > g.mole.x);
  }
}

static void number(const Pop *f) {
  int width = f->points < 100 ? 12 : f->points < 1000 ? 18 : 24;
  int x = (int)pk_clamp(f->x - width/2,2,PK_W-width-2);
  int y = f->y-11-(42-f->life)/3;
  if (f->y < 34) y = f->y + 6 - (42-f->life)/3;
  if (y < 12) y = 12;
  for (int k = 0; k <= 4; ++k) {
    int a = x + (k < 4 ? dx[k] : 0), b = y + (k < 4 ? dy[k] : 0);
    int c = k == 4 ? f->color : LCD5;
    if (f->points < 0) {
      pk_sign(a,b,'-',c);
      pk_num(a+6,b,1,c);
    } else pk_num(a,b,f->points,c);
  }
}

static void hud(void) {
  pk_hud(g.hearts,3,-1);
  pk_art(PK_ART(bombIcon),35,2,0);
  pk_num(44,2,g.capacity - !!g.bomb[0].time - !!g.bomb[1].time,LCD5);
  pk_art(PK_ART(fireIcon),55,2,0);
  pk_num(64,2,g.range,LCD5);
  if (g.boots) {
    pk_art(PK_ART(bootIcon),75,2,0);
    pk_num(84,2,g.boots,LCD5);
  }
  pk_art(PK_ART(flag),104,2,0);
  pk_num(113,2,g.level+1,LCD5);
  if (g.combo >= 2) {
    pk_sign(134,1,'x',LCD5);
    pk_num(141,1,g.combo,LCD5);
    pk_box(134,9,g.streak/20,1,LCD4);
  }
}

static void draw(void) {
  ground();
  door();
  for (int i = 0; i < N; ++i) {
    if (g.loot[i] && !g.flame[i] && g.tile[i] == PATH) treasure(i);
    if (g.warning[i] && g.warning[i] <= GLOW) shimmer(i);
    if (g.flame[i]) explosion(i);
  }
  const Bomb *held = 0;
  for (int j = 0; j < 2; ++j) if (g.bomb[j].time) {
    if (!g.dive && g.bomb[j].cell == cell(g.mole)) held = &g.bomb[j];
    else draw_bomb(&g.bomb[j],0);
  }
  for (int j = 0; j < MAX_SNAILS; ++j) if (g.snail[j].live) draw_snail(&g.snail[j],j);
  pk_bits_draw(0,0);
  for (int i = 0; i < POPS; ++i) if (g.pop[i].life) number(&g.pop[i]);
  draw_mole(held != 0);
  if (held) draw_bomb(held,1);
  if (g.clock >= SWARM-150) draw_bees();
  hud();
}

// The demo makes a decision at each junction. Aim two tiles ahead of
// a patrolling snail, allowing for a bounce off the end of its path.
static int aim(const Snail *s) {
  int k = cell(s->p), d = s->dir;
  for (int n = 0; n < 2; ++n) {
    if (!open_path(next(k,d))) d ^= 2;
    if (open_path(next(k,d))) k = next(k,d);
  }
  return k;
}

static int opportunity(int i, const int *target, Bomb *plan) {
  plan->cell = i;
  plan->reach = g.range;
  trace(plan);
  int value = 0;
  for (int k = 0; k < N; ++k)
    if (plan->ray[k] && g.tile[k] == BOX && !g.warning[k]) value += 17;
  for (int j = 0; j < MAX_SNAILS; ++j) if (g.snail[j].live) {
    if (plan->ray[target[j]] && !g.warning[target[j]]) value += 90;
    else if (plan->ray[cell(g.snail[j].p)]) value += 12;
  }
  return value;
}

static void bot(PkPad *p) {
  if (g.dive || !g.hearts || g.stop || g.clock < 12) return;
  if (!aligned(g.mole)) { p->keys = arrows[g.botDir]; return; }
  int here = cell(g.mole), dist[N], first[N], target[MAX_SNAILS], risk[N] = {0};
  uint8_t avoid[N] = {0};
  for (int j = 0; j < MAX_SNAILS; ++j) if (g.snail[j].live) {
    Snail *s = &g.snail[j];
    target[j] = aim(s);
    if (g.safe > 35) continue;
    for (int i = 0; i < N; ++i) {
      float r = distance2(s->p, center(i));
      if (r < 15*15) risk[i] += 180;
      else if (r < 24*24) risk[i] += 25;
    }
  }
  for (int i = 0; i < N; ++i) {
    if (g.clock >= SWARM && distance2(g.bees,center(i)) < 22*22) risk[i] += 140;
    avoid[i] = g.flame[i] || (g.warning[i] && g.warning[i] < 30) || risk[i] >= 140;
  }
  paths(here, dist, first, avoid);
  int ready = vacant(here) >= 0 && g.left && !g.warning[here];
  Bomb plan;
  int plant = ready && opportunity(here, target, &plan) >= 17;
  if (plant) {
    int shelter = 0;
    for (int i = 0; i < N; ++i)
      if (dist[i] <= 5 && !g.warning[i] && !plan.ray[i] && !risk[i]) shelter = 1;
    plant = shelter;
  }
  int best = -10000, dir = STILL;
  for (int i = 0; i < N; ++i) if (dist[i] < N) {
    int value = -dist[i]*10 - risk[i];
    if (g.warning[i] || (plant && plan.ray[i])) value -= 290;
    if (!g.left && i == g.door) value += 240;
    if (g.loot[i]) value += g.loot[i] == GEM ? 62 : 78;
    if (g.left && !plant && !g.warning[here]) {
      Bomb test;
      int merit = opportunity(i, target, &test);
      value += ready ? merit : merit / 2;
      // After clearing one end of the board it's worth crossing the
      // whole garden for a shot. Otherwise standing still wins on cost.
      if (ready && !g.loot[i] && (merit < 17 || i == here)) value -= 85;
    }
    if (value > best) { best = value; dir = first[i]; }
  }
  g.botDir = dir;
  p->keys = arrows[dir] | (plant ? PK_A : 0);
}

const PkGame pk_boom_buddy = {
  "boom-buddy", "BOOM BUDDY", "Arrows to walk, {A} drops a bomb. Then run!", PK_GAMEPAD,
  .start = start, .step = step, .draw = draw, .bot = bot
};
