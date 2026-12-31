// LAWN KING. The lawn is both the picture and the scorekeeper.
#include "../pocket.h"

enum { LEFT = 6, RIGHT = 185, TOP = 25, BOTTOM = 121, BEDS = 6, HILLS = 3,
       CLIPS = 48, POPS = 6, FULL = 1550, TURBO = 76, SWEEP = 116, STONE = 6 };
static const float PI = 3.14159265f;

typedef struct { int x, y, tall, broken, close, tipped; } Bed;
typedef struct { int x, y, age, close, spread; } Hill;
typedef struct { float x, y, z, vx, vy, vz; int ink; } Clip;
typedef struct { int x, y, points, time, ink; } Pop;

static struct Lawn {
  // 0 and 1 are the two directions of cut. 2..4 are standing grass.
  uint8_t turf[PK_H][PK_W];
  int total, cut, level, mirror, pond, deep, clock, age, all, sweep, stars, prize;
  float x, y, a, speed, turn, travel, straight, line;
  int reverse, press, boost, charge, hurt, stop, safe, chain, scraps, tick;
  Bed bed[BEDS];
  int beds;
  Hill hill[HILLS];
  int mole, dig;
  struct { float x, y, dx, dy; int nap, leap, mad, face; } cat;
  int bonus, bx, by, next, wings, timeUp, seconds;
  Clip clip[CLIPS];
  Pop pop[POPS];
  int blade, points;
  struct { int leg, x, y, wait; } pilot;
} g;

static float sq(float a) { return a * a; }
static float dist(float x, float y) { return sq(g.x - x) + sq(g.y - y); }
static float wrap(float a) { return a > PI ? a - 2*PI : a < -PI ? a + 2*PI : a; }
static int side(int x) { return g.mirror ? PK_W - 1 - x : x; }
static int flip(void) { return g.mirror ? PK_FLIP_X : 0; }

// Grass grows in little fans, with some breathing room between clumps.
static const char SOD[16][33] = {
  "33333333333333333333333333333333",
  "33333333333333333333333333333333",
  "33333323333333333333323333333333",
  "33323323323333333333323233333333",
  "33332323233333333333334333333333",
  "33333242333333333333333333333333",
  "33333343333333333333333333333333",
  "33333333333333333333333333333333",
  "33333333333333333333333332323333",
  "33333333333333233333333333222333",
  "33333333333333233233333333344333",
  "33333333333333322333333333333333",
  "33333333333333343333333333333333",
  "33233333333333333333333333333333",
  "33323333333333333333333333333333",
  "33333333333333333333333333333333"
};
static const int bank[][2] = {
  {2,10},{5,13},{11,15},{13,16},{15,17},{16,18},{16,19},{17,19},
  {18,19},{19,19},{19,18},{19,18},{19,17},{19,15},{19,15},{18,14},
  {18,14},{17,13},{16,12},{15,10},{14,6},{12,3},{9,1}
};
static const int paving[][2] = {
  {15,45}, {24,45}, {14,51}, {23,51}, {5,52}, {-4,52}
};
static int lawn(int x, int y) {
  int u = side(x);
  if (u < 43 && y < 44) return 0;
  if (u < 30 && y < 55) {
    for (int i = 0; i < 6; ++i)
      if (pk_absf(u-paving[i][0]) <= 4 && pk_absf(y-paving[i][1]) <= 3) return 0;
  }
  int dy = y - g.deep + 11;
  if (dy >= 0 && dy < 23 && x >= g.pond-bank[dy][0] && x <= g.pond+bank[dy][1]) return 0;
  for (int i = 0; i < g.beds; ++i) {
    Bed *b = &g.bed[i];
    if (pk_absf(y - b->y) <= (b->tall ? 11 : 4) &&
        pk_absf(x - b->x) <= (b->tall ? 4 : 11)) return 0;
  }
  return 1;
}

static void garden(void) {
  // Carry only the round clock and the visiting star into the next garden.
  int level = g.level + 1, all = g.all, next = g.next;
  g = (struct Lawn){0};
  g.level = level;
  g.all = all;
  g.next = next ? next : 20*60;
  g.mirror = (level - 1) % 2;
  g.pond = side(level % 3 == 1 ? 161 : level % 3 == 2 ? 139 : 105);
  g.deep = 38;
  g.beds = level < 4 ? level + 2 : BEDS;
  static const int beds[][BEDS][2] = {
    {{66,82}, {111,100}, {87,40}},
    {{51,99}, {131,79}, {77,39}, {166,106}},
    {{41,79}, {81,98}, {65,36}, {143,100}, {155,49}},
    {{50,96}, {84,80}, {68,37}, {161,100}, {87,111}, {114,49}},
    {{74,79}, {28,103}, {58,39}, {149,95}, {104,109}, {173,45}},
    {{56,97}, {133,80}, {65,39}, {92,110}, {153,34}, {25,81}}
  };
  for (int i = 0; i < g.beds; ++i) {
    int layout = level <= 6 ? level - 1 : 3 + (level - 1) % 3;
    int y = beds[layout][i][1], tall = y >= 94 && y <= 104;
    int shift = tall && level <= 2 ? 1 : 4;
    g.bed[i].tall = tall;
    g.bed[i].x = side(beds[layout][i][0] + pk_range(-shift,shift));
    g.bed[i].y = y + pk_range(-1,1);
  }
  for (int y = TOP; y <= BOTTOM; ++y) {
    for (int x = LEFT; x <= RIGHT; ++x) {
      int tile = (x + y/16 * 11 + (x/32%2)*6) % 32;
      if (lawn(x,y)) {
        g.turf[y][x] = SOD[(y+x/32*5) % 16][tile] - '0';
        ++g.total;
      } else g.turf[y][x] = STONE;
    }
  }
  g.x = side(17); g.y = 61; g.a = g.mirror ? PI : 0;
  g.cat.x = side(111); g.cat.y = 78;
  g.cat.nap = 315; g.cat.face = g.mirror ? -1 : 1;
  g.clock = (int)pk_maxf(26, 38 - (level-1)*3) * 60;
  g.dig = level == 1 ? 430 : 215;
  pk_bits_clear();
}

static void start(void) {
  g.level = g.all = g.next = 0;
  garden();
}

static void award(int x, int y, int n, int ink) {
  if (n < -pk.score) n = -pk.score;
  pk_add(n);
  g.pop[g.points++ % POPS] = (Pop){x, y, n, 48, ink};
}
static void flecks(float x, float y, float dx, float dy, int n) {
  for (int i = 0; i < n; ++i) {
    float v = .7f + pk_unit() * .95f, back = .35f + pk_unit() * .95f;
    Clip *c = &g.clip[g.blade++ % CLIPS];
    int col = pk_chance(.42f) ? LEAF : pk_chance(.6f) ? LCD1 : LCD0;
    int spout = 7;
    if (g.boost) {
      spout = i == 2 ? -11 : 11;
      if (spout < 0) v = -v;
    }
    *c = (Clip){x - spout*dy - 2*dx, y + spout*dx - 2*dy, 2, -dy*v - dx*back, dx*v - dy*back,
                .65f + pk_unit()*.75f, col};
  }
}
static void animate(void) {
  pk_bits_step();
  for (int i = 0; i < POPS; ++i) if (g.pop[i].time) --g.pop[i].time;
  for (int i = 0; i < CLIPS; ++i) {
    Clip *c = &g.clip[i];
    if (c->z <= 0) continue;
    c->x += c->vx; c->y += c->vy;
    c->z += c->vz; c->vz -= .14f;
  }
}

// A circular blade leaves no pinholes when the mower turns tightly.
static int mow(int x, int y, float dx, float dy) {
  int r = g.boost ? 13 : 8, fresh = 0;
  int light = (pk_absf(dx) > pk_absf(dy) ? dx : dy) > 0;
  for (int j = -r; j <= r; ++j) {
    if (y+j < TOP || y+j > BOTTOM) continue;
    int half = (int)pk_sqrt(r*r + r - j*j);
    for (int i = -half; i <= half; ++i) {
      if (x+i < LEFT || x+i > RIGHT) continue;
      uint8_t *t = &g.turf[y+j][x+i];
      if (*t < 2 || *t == STONE) continue;
      float cross = pk_absf(j*dx - i*dy);
      // Fold the blades in the direction of travel. The two wheel
      // tracks and the handful of short stalks catch the opposite light.
      int stalk = *t == LCD4;
      *t = light ^ (cross > r-1.35f) ^ stalk;
      ++fresh;
    }
  }
  return fresh;
}

static void cut(float dx, float dy) {
  float v = pk_absf(g.speed);
  if (v < .04f) { g.line = 0; return; }
  if (g.speed < 0) { dx = -dx; dy = -dy; }
  int n = mow(pk_round(g.x), pk_round(g.y), dx, dy);
  g.cut += n;
  if (n) {
    flecks(g.x, g.y, dx, dy, g.boost ? 3 : 1 + (n > 10));
    pk_add((g.scraps+n) / 20);
    g.scraps = (g.scraps+n) % 20;
    if (!g.safe && !g.boost && g.charge < FULL) {
      g.charge += n;
      if (g.charge >= FULL) {
        g.charge = FULL; pk_sound(S_POWER); pk_buzz(PK_LIGHT);
        pk_burst(g.x, g.y-5, 9, .85f, GOLD, CREAM);
      }
    }
    if ((g.tick += n) >= 260) { g.tick -= 260; pk_sound(S_TICK); }
  }
  if (pk_absf(wrap(g.a - g.straight)) > .34f || g.speed < 0) {
    g.line = 0; g.straight = g.a;
  }
  if (n) g.line += pk_minf(v, n*.1f);
  if (g.line > 42) {
    g.line -= 42;
    if (g.chain < 5) ++g.chain;
    award(g.x - dx*14, g.y - dy*14, 10*g.chain, GOLD);
    pk_sound(S_COIN); pk_buzz(PK_LIGHT);
    pk_burst(g.x-dx*8, g.y-dy*8, 5, .65f, GOLD, CREAM);
  }
}

static void hit(int x, int y, int cost) {
  g.stop = 3; g.hurt = 23; g.safe = 120;
  g.line = g.chain = g.boost = g.charge = 0;
  g.speed *= .28f;
  award(x, y, -cost, RED);
  pk_sound(S_HURT); pk_buzz(PK_HEAVY);
  pk_burst(x, y, 13, 1.25f, cost == 45 ? PLUM : BROWN, CREAM);
}

static void beds(void) {
  for (int i = 0; i < g.beds; ++i) {
    Bed *b = &g.bed[i];
    if (b->broken) continue;
    float dx = pk_absf(g.x-b->x), dy = pk_absf(g.y-b->y);
    float d = b->tall ? sq(dx)+sq(pk_maxf(0,dy-6)) : sq(pk_maxf(0,dx-6))+sq(dy);
    if (d < 42 && !g.safe) {
      b->broken = 1;
      hit(b->x,b->y,45);
    } else if (!b->tipped) {
      if (d < 121 && !g.safe) b->close = 1;
      if (b->close && d > 150) {
        b->tipped = 1;
        award(b->x,b->y,25,CREAM);
        pk_sound(S_GEM); pk_buzz(PK_LIGHT);
        pk_burst(b->x,b->y-3,7,.75f,GOLD,CREAM);
      }
    }
  }
}

static void cat(void) {
  float x = g.cat.x, y = g.cat.y;
  if (!g.sweep && g.cat.mad < 75 && dist(x,y) < 15*15) {
    // Spring across the swath instead of running along it.
    g.cat.nap = 0; g.cat.leap = 30; g.cat.mad = 145;
    g.cat.dx = x < 43 ? 1 : x > 149 ? -1 : (x > g.x ? 1 : -1);
    g.cat.dy = y < 74 ? .78f : y > 92 ? -.78f : (y > g.y ? .78f : -.78f);
    pk_sound(S_JUMP); pk_buzz(PK_LIGHT); pk_puff(x, y, 5, LCD1);
  }
  if (g.cat.mad) --g.cat.mad;
  if (g.cat.nap) {
    if (!--g.cat.nap) {
      g.cat.dx = g.cat.face;
      g.cat.dy = pk_chance(.5f) ? .22f : -.22f;
    }
    return;
  }
  float speed = g.cat.leap ? .84f : .215f;
  if (g.cat.leap && !--g.cat.leap) {
    pk_puff(x, y, 5, LCD1); pk_sound(S_BOUNCE);
    g.cat.dy *= .3f;
  }
  if (x < 18 || x > 174) {
    g.cat.dx = x < 18 ? 1 : -1;
    if (!g.cat.mad) g.cat.nap = 270;
  }
  if ((y < 60 && g.cat.dy < 0) || (y > 111 && g.cat.dy > 0)) g.cat.dy = -g.cat.dy;
  g.cat.face = g.cat.dx < 0 ? -1 : 1;
  g.cat.x += g.cat.dx * speed;
  g.cat.y += g.cat.dy * speed;
}

// Keep the warning, the dirt and the star clear of the scenery.
static int open_patch(int x, int y, int w) {
  for (int j = -6; j <= 6; j += 6) {
    for (int i = -w; i <= w; i += w/2)
      if (!lawn(x+i,y+j)) return 0;
  }
  for (int i = 0; i < HILLS; ++i) {
    Hill *h = &g.hill[i];
    if (h->age && pk_absf(h->x-x) < w+h->spread+12 && pk_absf(h->y-y) < 18) return 0;
  }
  return dist(x,y) > 42*42 && sq(g.cat.x-x) + sq(g.cat.y-y) > 24*24;
}

static void mole(void) {
  if (!--g.dig) {
    int spread = g.all >= 45*60 ? 7 : 0;
    g.dig = 20;
    for (int i = 0; i < 32; ++i) {
      int x = pk_range(26,166), y = pk_range(38,110);
      if (!open_patch(x,y,10+spread) ||
          (g.bonus && sq(g.bx-x) + sq(g.by-y) < 30*30)) continue;
      g.hill[g.mole++ % HILLS] = (Hill){x, y, 1, 0, spread};
      g.dig = spread ? 300 : 400;
      pk_sound(S_MOVE);
      break;
    }
  }
  for (int i = 0; i < HILLS; ++i) {
    Hill *h = &g.hill[i];
    if (!h->age) continue;
    float d = sq(pk_absf(g.x-h->x)-h->spread) + sq(g.y-h->y);
    // Wait for a passing mower to clear the hole before throwing dirt.
    if (h->age == 85 && d < 16*16) {
      if (g.speed == 0) h->age = 0;
      continue;
    }
    if (++h->age == 86) {
      pk_burst(h->x-h->spread,h->y,13,1.15f,BROWN,LCD4);
      if (h->spread) pk_burst(h->x+h->spread,h->y,13,1.15f,BROWN,LCD4);
      pk_sound(S_BOUNCE);
    }
    if (h->age < 110) continue;
    if (h->age >= 645) { h->age = 0; continue; }
    if (d < (g.boost ? 14*14 : 8*8) && !g.safe) {
      h->age = 0;
      if (!g.boost) hit(h->x,h->y,30);
      else {
        award(h->x,h->y,h->spread ? 100 : 50,GOLD);
        pk_sound(S_HIT); pk_buzz(PK_MEDIUM);
        pk_burst(h->x,h->y,17,1.25f,BROWN,GOLD);
      }
    } else if (d < 14*14 && !g.safe) h->close = 1;
    else if (h->close && d > 17*17) {
      award(h->x,h->y,h->spread ? 40 : 20,CREAM);
      pk_sound(S_COIN); pk_buzz(PK_LIGHT);
      pk_burst(h->x,h->y,6,.8f,GOLD,CREAM);
      h->age = 0;
    }
  }
}

static void overtime(int seconds) {
  g.clock += seconds * 60;
  g.timeUp = 52;
  g.seconds = seconds;
  pk_sound(S_SELECT); pk_buzz(PK_LIGHT);
}
static void star(void) {
  if (g.all >= g.next && !g.bonus) {
    int x = pk_range(25,168), y = pk_range(40,108);
    if (!open_patch(x,y,10)) return;
    g.wings = g.all >= 80*60;
    g.bx = x; g.by = y;
    g.bonus = 600; g.next += 15*60;
    pk_burst(x,y,10,1,GOLD,CREAM); pk_sound(S_SELECT);
  }
  if (g.bonus) {
    --g.bonus;
    if (dist(g.bx,g.by) < (g.wings ? 18*18 : 15*15)) {
      award(g.bx,g.by,g.wings ? 200 : 100,GOLD); g.bonus = 0;
      overtime(g.wings ? 6 : 3); g.charge = FULL;
      pk_sound(S_GEM); pk_buzz(PK_MEDIUM); pk_burst(g.bx,g.by,18,1.2f,GOLD,CREAM);
    }
  }
}


// When a wheel meets a kerb it rolls along it. Keep an escape route even
// for a thumb that holds the gas all the way into a corner.
static void slide(float nx, float ny, float depth) {
  g.x += nx*depth; g.y += ny*depth;
  float dx = pk_cos(g.a), dy = pk_sin(g.a);
  if ((dx*nx + dy*ny)*g.speed >= 0) return;
  float along = nx*dy - ny*dx;
  float sign = pk_absf(along) < .14f ? (g.turn < 0 ? 1 : -1) : (along > 0 ? 1 : -1);
  float push = sign*g.speed*(1-pk_absf(along));
  g.x -= ny*push; g.y += nx*push;
  g.a = wrap(g.a - sign*g.speed*.14f);
}

static void drive(const PkPad *p) {
  float gas = pk_clamp(p->gas/.70f,0,1), brake = pk_clamp(p->brake/.7f,0,1);
  float steer = pk_clamp((pk_absf(p->steer)-.07f)/.61f,0,1);
  steer *= .58f + .42f*steer;
  g.turn = pk_mix(g.turn, p->steer < 0 ? -steer : steer, .32f);
  if (pk_absf(g.turn) < .005f) g.turn = 0;
  if (g.press && !g.boost && g.charge >= FULL) {
    g.boost = TURBO; g.press = g.charge = 0;
    pk_sound(S_WHOOSH); pk_buzz(PK_MEDIUM);
    pk_burst(g.x, g.y, 12, 1.1f, AQUA, CREAM);
  }
  if (g.press) --g.press;
  float want = gas * (g.boost ? 1.08f : .65f);
  if (brake > .08f) {
    want = 0;
    if (g.speed <= 0 && g.reverse < 9) ++g.reverse;
    if (g.reverse == 9) want = -.43f*brake;
  } else g.reverse = 0;
  if (g.hurt > 6) want *= .45f;
  g.speed = pk_toward(g.speed,want,brake > .08f ? .10f : .052f);
  if (!g.speed) { g.line = g.chain = 0; return; }
  g.travel += pk_absf(g.speed);
  g.a = wrap(g.a + g.turn*pk_clamp(g.speed*.148f,-.107f,.107f));
  // Small hand tremors shouldn't spoil a straight pass.
  if (!steer && pk_absf(g.turn)<.04f) {
    float axis = pk_round(g.a*2/PI)*PI*.5f;
    if (pk_absf(axis-g.a)<.075f) g.a = pk_toward(g.a,axis,.008f);
  }
  g.x += pk_cos(g.a)*g.speed; g.y += pk_sin(g.a)*g.speed;
  float s = g.mirror ? -1 : 1;
  float wall = (side(47) - g.x)*s;
  if (wall > 0 && g.y < 48) {
    if (wall < 48 - g.y) slide(s,0,wall);
    else slide(0,1,48-g.y);
  }
  float px = g.x - g.pond, py = g.y - g.deep;
  float r = pk_sqrt(sq(px/23) + sq(py/16));
  if (r < 1 && r > 0) {
    float nx = px/529, ny = py/256;
    float len = pk_sqrt(nx*nx + ny*ny);
    slide(nx/len,ny/len,(1-r)*r/len);
  }
  if (g.x < 12) slide(1,0,12-g.x);
  if (g.x > 179) slide(-1,0,g.x-179);
  if (g.y < 32) slide(0,1,32-g.y);
  if (g.y > 115) slide(0,-1,g.y-115);
  g.x = pk_clamp(g.x,12,179); g.y = pk_clamp(g.y,32,115);
  cut(pk_cos(g.a),pk_sin(g.a));
}

static void finish(void) {
  int perfect = 1, flowers = 0;
  for (int i = 0; i < g.beds; ++i) {
    if (g.bed[i].broken) perfect = 0;
    else flowers += 35;
  }
  g.stars = 1 + perfect + (g.clock >= 8*60);
  g.prize = 100 + flowers + g.clock/6 + g.stars*50;
  g.sweep = SWEEP;
  g.speed = 0;
  g.boost = g.hurt = g.safe = g.bonus = g.timeUp = 0;
  for (int i = 0; i < HILLS; ++i) g.hill[i].age = 0;
  pk_sound(S_WIN); pk_buzz(PK_HEAVY);
}
static void celebrate(void) {
  int t = SWEEP - g.sweep;
  // Roll the last blades flat in a wave from the house.
  for (int i = 0; i < 5 && t*5+i < PK_W; ++i) {
    int x = side(t*5+i);
    for (int y = TOP; y <= BOTTOM; ++y) {
      uint8_t *p = &g.turf[y][x];
      if (*p >= 2 && *p != STONE) {
        *p = (y/15) & 1; ++g.cut;
        if (pk_chance(.08f)) flecks(x,y,1,0,1);
      }
    }
  }
  for (int i = 0; i < g.stars; ++i) if (t == 32 + i*13) {
    pk_burst(76+i*20,60,15,1.1f,GOLD,CREAM);
    pk_sound(S_GEM); pk_buzz(PK_LIGHT);
  }
  if (t == 60) award(96,94,g.prize,GOLD);
  if (!--g.sweep) garden();
}

static void step(const PkPad *p) {
  if (p->pressed & PK_A) g.press = 6;
  if (g.stop) { --g.stop; return; }
  animate();
  if (g.sweep) { cat(); celebrate(); return; }
  ++g.age; ++g.all;
  if (g.hurt) --g.hurt;
  if (g.safe) --g.safe;
  if (g.boost) --g.boost;
  if (g.timeUp) --g.timeUp;
  int before = g.cut*10/g.total;
  drive(p);
  int now = g.cut*10/g.total;
  if (before < now && (now == 3 || now == 6))
    overtime((int)pk_maxf(2, 12 - 2*g.level));
  beds(); cat(); mole(); star();
  if (g.cut*10 >= g.total*9) { finish(); return; }
  if (--g.clock <= 0) { pk_buzz(PK_MEDIUM); pk_over(); }
  else if (g.clock <= 5*60 && g.clock%60 == 0) pk_sound(S_TICK);
}

// Line up with a row, easing around the flowers. Use shorter passes in
// the lower meadow so the driver keeps coming back into view on the shelf.
static void aim(void) {
  static const uint8_t rows[][2] = {
    {0,61},{0,32},{49,32},{49,48},{0,48},{0,61},
    {177,61},{177,74},{14,74}
  };
  int i = g.pilot.leg++;
  if (i < 9) {
    g.pilot.x = rows[i][0] ? side(rows[i][0]) : g.pond + (g.mirror ? 30 : -30);
    g.pilot.y = rows[i][1];
    g.pilot.wait = 340;
  } else if (i < 31) {
    int n = i-9;
    g.pilot.x = side(14 + 15*((n+1)/2));
    g.pilot.y = n%4 < 2 ? 115 : 82;
    for (int j = 0; j < g.beds; ++j) {
      Bed *b = &g.bed[j];
      int gap = g.pilot.x - b->x;
      if (b->broken || pk_absf(gap) > 20) continue;
      if (b->tall && pk_absf(gap) < 9) g.pilot.x = b->x + (gap < 0 ? -9 : 9);
      if (!b->tall && pk_absf(g.pilot.y-b->y) <= 9)
        g.pilot.y = b->y + (b->y > 96 ? -10 : 10);
    }
    g.pilot.wait = 118;
  } else {
    float best = -999;
    for (int y = 32; y <= 115; y += 9) for (int x = 13; x <= 179; x += 9) {
      if (!lawn(x,y) || dist(x,y) < 16*16) continue;
      float value = -pk_sqrt(dist(x,y))*.18f;
      for (int j = y-7; j <= y+7; j += 2) for (int k = x-7; k <= x+7; k += 2) {
        int t = g.turf[j][k];
        value += (t >= 2 && t < STONE);
      }
      if (value > best) { best = value; g.pilot.x = x; g.pilot.y = y; }
    }
    g.pilot.wait = 180;
  }
}
static void bot(PkPad *p) {
  if (g.sweep || g.stop) return;
  if (!g.pilot.wait || dist(g.pilot.x,g.pilot.y) < 7*7) aim();
  --g.pilot.wait;
  float dx = g.pilot.x - g.x, dy = g.pilot.y - g.y;
  float reach = dx*dx + dy*dy;
  int use = 0;
  if (pk_absf(dx)>16 && pk_absf(dy)<12) {
    int sign = dx < 0 ? -1 : 1;
    dx = sign*16;
    for (int i=0; i<g.beds; ++i) {
      Bed *b = &g.bed[i];
      float ahead = sign*(b->x-g.x), off = g.pilot.y-b->y;
      if (!b->broken && ahead>-11 && ahead<32 && pk_absf(off)<9)
        dy = b->y + (off<0 ? -9 : 9) - g.y;
    }
    for (int i=0; i<HILLS; ++i) {
      Hill *h = &g.hill[i];
      float ahead = sign*(h->x-g.x), off = g.pilot.y-h->y;
      if (!h->age || ahead<0 || ahead>30 || pk_absf(off)>10) continue;
      if (g.charge >= FULL && ahead < 20) use = 1;
      else if (!g.boost) dy = h->y + (off<0 ? -11 : 11) - g.y;
    }
  }
  float diff = wrap(pk_atan2(dy,dx) - g.a);
  p->gas = pk_absf(diff) > .65f ? .52f : .67f;
  p->steer = pk_clamp(diff*2.15f,-.70f,.70f);
  if (g.charge >= FULL && !g.boost && (use || (pk_absf(diff)<.2f && reach>45*45))) p->keys = PK_A;
}

// The back fence, the gardener's cottage and the stepping stones.
static const char *const HEDGE[] = {
  "......44444.......",
  "...4441122244.....",
  "..41201122212444..",
  ".4211122321211124.",
  ".4122233322110224.",
  "422132222333112234",
  "412222113322233234",
  "423321223221223334",
  "432333332312233344",
  ".4333223233334344.",
  "..44333334443444..",
  "....44444..444...."
};
static const char *const PALE[] = {
  "..44...", ".4004..", "400014.", "401124.", "401124.", "401324.",
  "401124.", "401124.", "411224.", "412324.", "422334.", "433334."
};
static const char *const POST[] = {
  "..55555..", ".5000005.", "501111125", "555555555", ".5111125.",
  ".5012125.", ".5012125.", ".5012125.", ".5012125.", ".5012125.",
  ".5112225.", ".5122325.", ".5223325.", ".5333345.", "..55555.."
};
static const char *const VINE[] = {
  "....4444.......",
  "..4412114..44..",
  ".4112302244114.",
  ".4134124320124.",
  ".4244332123344.",
  "44314.4334424..",
  "41224..44.44...",
  ".424...........",
  "..4............"
};
static const char *const SHINGLE[] = {
  "41111112", "32222223", "32222223", "43333334"
};
static const char *const EAVE[] = {
  "22234515....", "33334515....", "111224515...", "222234515...",
  "2222334515..", "3333344515..", "11111224515.", "22222234515.",
  "222222334515", "333333344515", "111111122451", "222222234451"
};
static const char *const GABLE[] = {
  "........5........",
  ".......505.......",
  "......50105......",
  ".....5014415.....",
  "....501433415....",
  "...50140000415...",
  "..5014012210415..",
  ".501404444440415.",
  "50140533333350415",
  "55445000000054455",
  "...45044544054...",
  "...45140540154...",
  "...45140540154...",
  "...45244444254...",
  "..5000000000005..",
  "...55555555555..."
};
static const char *const DOOR[] = {
  ".55555555555.", "5000000000015", "5055555555525", "5053323323525",
  "5052555552525", "505250w152525", "5052510152525", "5052555552525",
  "5052332332525", "5052332340525", "5052332342525", "5052332332525",
  "5052332332525", "5153333333525", "5555555555555", "5001111111125", "5333333333345"
};
static const char *const WINDOW[] = {
  "....55555555555....",
  "5555500000000055555",
  "5234555555555554235",
  "53145ww0w5ww1154325",
  "52345w0ww5w01154325",
  "533450ww05w11154335",
  "5234555555555554325",
  "53345ww115w01154335",
  "52345w1115011154325",
  "5555555555555555555",
  "..500000000000005..",
  "...5444444444445..."
};
static const char *const STONE_TILE[] = {
  ".3333333.", "300000013", "301111123", "301112123", "311111223", ".3333333."
};
static const char *const TILE_GRASS[] = {
  "..1....", "..2..1.", "1.2.12.", ".22.2.2", "332232.", ".4344.."
};

static void cottage(void) {
  int x = g.mirror ? PK_W-42 : 0;
  pk_box(x,23,42,21,LCD5);
  pk_box(x+1,25,40,16,LCD1);
  for (int y = 26; y <= 40; y += 4) {
    pk_box(x,y,40,1,LCD2);
    for (int i = y%8; i < 40; i+=10) pk_box(x+i,y+1,1,3,LCD2);
  }
  pk_box(x,24,40,3,LCD3);
  pk_box(side(39),24,2,17,LCD3);
  pk_box(x,41,40,1,LCD3);
  pk_art(PK_ART(DOOR),side(19)-6,27,flip());
  pk_art(PK_ART(WINDOW),side(33)-9,28,flip());
  pk_art(PK_ART(WINDOW),side(1)-9,28,flip());
  for (int y = 9; y < 23; y+=4) {
    for (int i = -4+(y/4%2)*4; i < 34; i+=8)
      pk_art(PK_ART(SHINGLE),g.mirror ? PK_W-i-8 : i,y,flip());
  }
  pk_art(PK_ART(EAVE),g.mirror ? PK_W-45 : 33,11,flip());
  int edge = g.mirror ? PK_W-46 : 0;
  pk_box(edge,23,46,3,LCD5);
  pk_box(edge,23,46,1,LCD1);
  pk_art(PK_ART(GABLE),side(19)-8,10,flip());
  for (int i = 0; i < 6; ++i)
    pk_art(PK_ART(STONE_TILE),side(paving[i][0])-4,paving[i][1]-2,flip());
  pk_art(PK_ART(HEDGE),side(3)-9,35,flip());
  pk_art(PK_ART(TILE_GRASS),side(34)-3,41,flip());
}

static void fence(void) {
  pk_box(0,PK_HUD,PK_W,TOP-PK_HUD,LCD3);
  for (int x = 0; x < PK_W; x += 16)
    pk_art(PK_ART(HEDGE),x-1,8+(x/16%3),x%32 ? 0 : PK_FLIP_X);
  for (int j = 0; j <= 5; j+=5) {
    pk_box(0,16+j,PK_W,4,LCD4);
    pk_box(0,17+j,PK_W,1,LCD1);
    pk_box(0,18+j,PK_W,1,LCD2);
  }
  for (int x = 0; x < PK_W; x += 8) {
    if (x%48 == 0) pk_art(PK_ART(POST),x-1,11,0);
    else pk_art(PK_ART(PALE),x,13,0);
  }
  pk_art(PK_ART(VINE),side(63)-7,13,0);
  pk_art(PK_ART(VINE),side(149)-7,12,PK_FLIP_X);
  for (int y = 19; y < 123; y += 10) {
    pk_art(PK_ART(HEDGE),-12+(y/10%2),y,0);
    pk_art(PK_ART(HEDGE),186-(y/10%2),y,PK_FLIP_X);
  }
  for (int x = -5; x < PK_W; x+=15)
    pk_art(PK_ART(HEDGE),x,119+(x+5)/15%4,(x+5)%30 ? PK_FLIP_X : 0);
  pk_art(PK_ART(VINE),-5,71,0); pk_art(PK_ART(VINE),183,98,PK_FLIP_X);
  cottage();
}

static const char *const ROCK[] = {
  "..4444..", ".400114.", "40111124", "41112234", ".422334.", "..4444.."
};
static const char *const REED[] = {
  "...5.....", ".5.k...5.", ".k.k...k.", ".k.4.1.k.", ".4.4.2.4.",
  ".4.4.2.4.", "144232141", ".1433321.", "..44444.."
};
static const char *const LILY[] = {
  "...2444..", ".4211244.", "421111234", "41122...4", "422222334", ".4333334.", "..44444.."
};
static const char *const FROG[] = {
  ".55....55.", "5w054450w5", "5w551155w5", ".41111114.",
  "4424444244", "4120000214", ".44....44."
};
static void water(void) {
  int x = g.pond, y = g.deep;
  for (int i = 0; i < 23; ++i) {
    int l = x - bank[i][0], w = bank[i][0]+bank[i][1]+1, yy = y-11+i;
    pk_box(l,yy,w,1,LCD4);
    if (i > 0 && i < 22) pk_box(l+1,yy,w-2,1,i<7 ? LCD2 : LCD1);
    if (i > 1 && i < 21) pk_box(l+2,yy,w-4,1,NAVY);
    if (i > 3 && i < 21) pk_box(l+3,yy,w-6,1,BLUE);
    if (i > 5 && i < 20) pk_box(l+4,yy,w-8,1,AQUA);
  }
  for (int i = 0; i < 3; ++i) {
    int p = (pk.frame/4 + i*19)%48, w = p < 24 ? p/5 : (47-p)/5;
    pk_box(x-8+i*7+p/8,y+4-(i*5)%9,w,1,CREAM);
  }
  pk_art(PK_ART(ROCK),x-17,y-6,0);
  pk_art(PK_ART(ROCK),x-12,y-10,0);
  pk_art(PK_ART(REED),x-16,y-12,0);
  pk_art(PK_ART(ROCK),x+6,y+5,0);
  pk_art(PK_ART(ROCK),x+12,y,0);
  pk_art(PK_ART(REED),x+11,y-6,0);
  pk_art(PK_ART(LILY),x-13,y+1,0);
  pk_art(PK_ART(LILY),x+1,y-6,0);
  int t = pk.frame%400, home = t < 200;
  t %= 200;
  int hop = t < 180 ? 0 : t-180;
  int u = home ? hop : 20-hop;
  int a = x + 1 - 14*u/20, b = y-10 + 7*u/20 - hop*(20-hop)/13;
  pk_art(PK_ART(FROG),a,b,home ? 0 : PK_FLIP_X);
  if (t > 104 && t < 115) pk_box(a+1,b+2,8,1,LCD4);
  if (t < 13) {
    pk_box(a-t/3,b+7,t/3,1,CREAM);
    pk_box(a+10,b+7,t/3,1,CREAM);
  }
}

static const char *const SOIL[] = {
  "...44444444444444444...",
  ".442111121111112111244.",
  "41244444444444444444214",
  "42434333433333433343424",
  "44333334333433333433344",
  "41343333433343343333414",
  "42144444444444444444124",
  ".421112111112111121124.",
  "..4444444444444444444.."
};
static const char *const BORDER[] = {
  "..44444..", ".4211124.", "414444414", "424333424", "414334414", "424343424",
  "424333424", "414333414", "424334424", "424343424", "414433414", "424333424",
  "424333424", "414334414", "424333424", "424433424", "414343414", "424333424",
  "424333424", "414333414", "424444424", ".4211124.", "..44444.."
};
static const char *const DAISY[] = {
  "..555..", ".5www5.", "5wwyww5", "5wyoyw5", ".5www5.", "..545..",
  "42.4.14", ".42414.", "..444.."
};
static const char *const POSY[] = {
  "..555..", ".5wpw5.", "5wpppw5", "5ppyyp5", ".5ppp5.", "..545..",
  "42.4.14", ".42414.", "..444.."
};
static void flowers(void) {
  for (int i = 0; i < g.beds; ++i) {
    Bed *b = &g.bed[i];
    if (b->tall) pk_art(PK_ART(BORDER),b->x-4,b->y-11,0);
    else pk_art(PK_ART(SOIL),b->x-11,b->y-4,0);
    for (int j = -1; j <= 1; ++j) {
      int x = b->x + (b->tall ? 0 : 7*j);
      int y = b->y + (b->tall ? 7*j+2 : j ? 2 : 0);
      int sway = ((pk.frame/15 + i*5 + j + 2) % 12 == 0);
      if (b->broken) { pk_box(x-2,y-2,4,1,LCD4); pk_dot(x+1,y-3,PLUM); }
      else pk_art((i+j)%2 ? PK_ART(DAISY) : PK_ART(POSY),x-3+sway,y-8,0);
    }
  }
}

static void field(void) {
  pk_clear(LCD3);
  for (int y = TOP; y <= BOTTOM; ++y) {
    int x = LEFT;
    while (x <= RIGHT) {
      int start = x, c = g.turf[y][x];
      while (x <= RIGHT && g.turf[y][x] == c) ++x;
      if (c != LCD3 && c != STONE) pk_box(start,y,x-start,1,c);
      if (c < 2) {
        for (int i = start; i < x; ++i) {
          // The uncut edge casts a little shadow onto the new stripe.
          int above = g.turf[y-1][i];
          if (above == LCD3)
            pk_dot(i,y,LCD2);
        }
      }
    }
  }
  // A travelling ripple in the taller clumps.
  for (int j = 0; j < 5; ++j) for (int i = 0; i < 5; ++i) {
    int x = 14 + i*34 + (j*13 + i*3)%19, y = 32 + j*19 + (i*4 + j*7)%11;
    if (g.turf[y][x] != LCD3 || g.turf[y-4][x-3] < 2 || g.turf[y-4][x+3] < 2) continue;
    int breeze = (pk.frame/8+14-i+j)%14;
    pk_art(PK_ART(TILE_GRASS),x-3,y-5,(breeze < 3) ? PK_FLIP_X : 0);
    if (!breeze) pk_dot(x+2,y-5,LCD0);
  }
  fence();
  water();
  flowers();
}


// The tabby curls up, lifts its tail to walk and goes stiff-legged in the air.
static const char *const NAP[] = {
  ".........5...5..",
  "...55555.55.55..",
  "..5wwwoo5so5os5.",
  ".5wwowwo5wooww5.",
  "5wwwoowwo5wwww5.",
  "5owwwwww5w55w55.",
  "5o5555ow5wwkww5.",
  "5wwooo555owww5..",
  ".555555555555..."
};
static const char *const TABBY[] = {
  "........5....5.",
  "5.......55..55.",
  "5o5....5so55os5",
  ".5o55555woooow5",
  ".55woww5w5ww5w5",
  "..5wooo5w5ww5w5",
  "..5wwoow5wwkww5",
  "..5wwwwwwo5555.",
  "...55555555...."
};
static const char *const LEAP[] = {
  "...5..55.55..5....5.",
  "..5o55ww5ww55w5..55.",
  "5.5wowwowwow5wo55os5",
  "5o5woowwooww5woooow5",
  ".5owwwwwwowww5w5w5w5",
  "..5wwwwwwwwww5wwkww5",
  "..5wo555555ww555555.",
  ".5ww5......5ww55w5..",
  "5ww5........5ww55...",
  ".55..........55....."
};
static const char *const PAWS[][2] = {
  {"...5w5..5w5....","...555..555...."},
  {"..5w5....5w5...","..555....555..."},
  {"....5w55w5.....","....555555....."}
};
static const char *const PUFF[] = {
  "..333..", ".3ww03.", "3ww0003", "3w00003", ".30003.", "..333.."
};
static const char *const ALERT[] = {
  "..55555..", ".5wwwww5.", "5wwwrwww5", "5wwwrwww5", "5wwwrwww5",
  "5wwwwwww5", "5wwwrwww5", ".5wwwww5.", "..55w55..", "...55...."
};
static const char *const GRUMP[] = {
  "...55555...", "..5wwwww5..", ".5wk5wk5w5.", "5w5w5k5k5w5",
  ".5w5k5w5w5.", "..5wwwww5..", "...55555..."
};
static const char *const DIRT[] = {
  "......55555......",
  "....55sskkk55....",
  "..55skkkskkkk5...",
  ".5skkkskkk4kkk55.",
  "5kkskk4kk4kkk4kk5",
  ".544444444444445.",
  "...55555555555..."
};
static const char *const FLAG[] = {
  "5555555.", "5wrrrrd5", "5rrddd5.", "555555..", "5.......", "5......."
};
static const char *const MOLE[] = {
  "...55555...", "..5333345..", ".534444445.", ".54w5w5w45.",
  ".54wwrww45.", "5ss5www5ss5", "55555555555"
};
static void tabby(void) {
  int x = pk_round(g.cat.x), y = pk_round(g.cat.y), f = g.cat.face < 0 ? PK_FLIP_X : 0;
  pk_dim(x-5,y-1,11,3);
  if (g.cat.nap) {
    int t = pk.frame/12%8;
    pk_art(PK_ART(NAP),x-8,y-8-(t>4),f);
    int xx = x+7*g.cat.face;
    if (t>3) pk_art(PK_ART(PUFF),xx-3,y-7-t,0);
    else pk_box(xx,y-7-t,2,2,CREAM);
  } else {
    int t = g.cat.leap;
    y -= t*(30-t)/19;
    int feet = t ? 1 : (pk.frame/7%4 == 1 ? 1 : pk.frame/7%4 == 3 ? 2 : 0);
    if (t) pk_art(PK_ART(LEAP),x-10,y-9,f);
    else {
      pk_art(PK_ART(TABBY),x-7,y-10+(feet==0),f);
      pk_art((PkArt){PAWS[feet],2},x-7,y-1,f);
    }
    if (g.cat.mad) {
      if (!t) pk_box(x+4*g.cat.face-2,y-6,5,1,LCD5);
      pk_art(PK_ART(GRUMP),x-5,y-20-(pk.frame/9%2),pk.frame/10%2);
    }
  }
}

static void holes(void) {
  for (int i = 0; i < HILLS; ++i) {
    Hill *h = &g.hill[i];
    int t = h->age, x = h->x, y = h->y;
    if (!t) continue;
    if (t < 86) {
      pk_box(x-6-h->spread,y,13+2*h->spread,2,LCD5);
      if (h->spread) {
        pk_box(x-12,y-1,5,1,BROWN); pk_box(x+8,y-1,5,1,BROWN);
      }
      pk_box(x-4,y-1,9,1,BROWN);
      if (t > 16) pk_art(PK_ART(MOLE),x-5,y-6-(t/7%2),0);
      pk_art(PK_ART(ALERT),x-4,y-18-(t/10%2),0);
    } else {
      int j = t>610;
      pk_art(PK_ART(DIRT),x-h->spread-8,y-4+j,0);
      if (h->spread) pk_art(PK_ART(DIRT),x+h->spread-8,y-4+j,PK_FLIP_X);
      pk_art(PK_ART(FLAG),x-h->spread-1,y-9+j,0);
    }
  }
}

static const char *const STAR[] = {
  "......5......",
  ".....5w5.....",
  ".....5y5.....",
  "....5wyy5....",
  ".555wyyy5555.",
  "5wwyyyyyyyyo5",
  ".5yyyyyyyyo5.",
  "..5yyyyyyo5..",
  "...5yyyyy5...",
  "..5yyyoyyo5..",
  "..5yoo5oyo5..",
  "..5o55.55o5..",
  "..55.....55.."
};
static void twinkle(int x, int y) {
  pk_box(x-2,y,5,1,CREAM);
  pk_box(x,y-2,1,5,CREAM);
  pk_dot(x,y,GOLD);
}
static const char *const WING[] = {
  "5555....", "5www55..", ".50www5.", "5www00w5", ".50000w5", "..55555."
};
static void reward(void) {
  if (!g.bonus) return;
  int x = g.bx, y = g.by - 5 + pk_round(2*pk_sin(pk.frame*.1f));
  pk_dim(x-4,g.by+2,9,2);
  if (g.wings) {
    int flutter = pk.frame/7%2;
    pk_art(PK_ART(WING),x-12,y-5+3*flutter,flutter*PK_FLIP_Y);
    pk_art(PK_ART(WING),x+5,y-5+3*flutter,PK_FLIP_X|flutter*PK_FLIP_Y);
  }
  pk_art(PK_ART(STAR),x-6,y-6,0);
  int t = pk.frame/8%4;
  if (t & 1) twinkle(x + (t==1 ? 8 : -8),y-4);
}

// Wheel centres are projected from the axles. The hood, driver's face
// and hat stay upright, even in the oblique views.
static const char *const TYRE[] = {
  "..55555..", ".5223445.", "523444445", "534555445", "544505345",
  "544534345", ".5444445.", "..55555.."
};
static const char *const SMALL[] = {
  ".55555.", "5233445", "5355545", "5451545", "5445445", ".55555."
};
static const char *const DECK[] = {
  "...55555555555...",
  ".55wwyyyyyyyyy55.",
  "5wyoyyyoooyyyyyo5",
  "5yo55555555555oo5",
  "5y5nnnbbbbbbbn5o5",
  "5o5abbbbbbbbbn5o5",
  "5o5bbnnnnnnnbn5o5",
  ".55nnnnnnnnnnn55.",
  "..5ooooooooooo5..",
  "..5yyyyyyyyyyo5..",
  "...55555555555..."
};
static const char *const HOOD_E[] = {
  "...55555555.",
  "..5wwaaaaab5",
  ".5aabbbbbbby",
  "5abbbnnnbby5",
  "5bbbabbbbn55",
  "5bbbbbbnnn15",
  ".5nnnnnn555.",
  "..555555...."
};
static const char *const HOOD_SE[] = {
  "...55555....",
  "..5wwaaa55..",
  ".5wabbbaab5.",
  "5aabbbbbbb5.",
  "5bbnbbbbwwy5",
  "5bbbbaayyn55",
  ".5nbwwynn515",
  "..5nyyn5505.",
  "...5555015..",
  "......555..."
};
static const char *const HOOD_S[] = {
  "..5555555..",
  ".5wwaaaab5.",
  "5wabbnbbbb5",
  "5aabbbbbbb5",
  "5bbbbbbbbn5",
  "5wwwnnnwww5",
  "5yyy555yyy5",
  ".5nnnnnnn5.",
  ".500000015.",
  "..5555555.."
};
static const char *const HOOD_NE[] = {
  "......5555..",
  "....55wyyy5.",
  "..55waaaabw5",
  ".5waabbbbby5",
  "5aabbbbbbbn5",
  "5bbnbbbbbn5.",
  "5bbbnnnbn5..",
  ".5nbbbnn5...",
  "..555555...."
};
static const char *const HOOD_N[] = {
  "..5555555..",
  ".5yyybbby5.",
  "5wwaaaaabb5",
  "5aabbbbbbb5",
  "5abbbbbbbn5",
  "5bbnnnnnbn5",
  ".5bbbbbbn5.",
  "..5555555.."
};
static const char *const HAT[] = {
  "....555555.....",
  "...5wwyyyy5....",
  "...5wyyyyyo5...",
  "..5yyyyoyyo5...",
  "..5kkkkkkkk55..",
  ".5wwyyyyyyyyo5.",
  "5wyyyyyyyyyyyo5",
  ".55ooooooooo55.",
  "...555555555..."
};
static const char *const CROWN[] = {
  ".......5.......",
  ".5....5w5....5.",
  "5w5...5y5...5w5",
  "5yy5.5yoy5.5yo5",
  ".5yy5yyoyy5yo5.",
  ".5wyoyyyyyoyo5.",
  "..5yyyabaoyo5..",
  "..5ooooboooo5..",
  "..5wyyyyyyyo5..",
  "...555555555..."
};
static const char *const FACE[] = {
  ".5ksssssk5.",
  "5ss5sss5ss5",
  "5ss5sss5ss5",
  "5sossossos5",
  ".5skkkkks5.",
  "..5sssss5..",
  "...55555..."
};
static const char *const PROFILE[] = {
  ".5kksssss5.", "5kkksss5s5.", "5ksskss5ss5", "5ksksossso5",
  ".5kksskkk5.", "..5sssss5..", "...55555..."
};
static const char *const BACK[] = {
  ".5kkoookk5.", "5skkkkkkks5", "5skokkkoks5", ".5kkkkkkk5.",
  "..5kkkkk5..", "...55555..."
};
static const char *const JACKET[] = {
  ".5rrrrrd5", "5rrrddrd5", "5wbbwwbb5", "5abbbbbn5", ".5nnnnn5.", "..55555.."
};
static const char *const TAIL[][4] = {
  {"..555555.", ".5rrrrrd5", "5rrddd55.", ".55......"},
  {"5555.....", "5rrr5555.", ".55drrrd5", "...55555."},
  {"...55555.", "555rrrrd5", "5rrr5555.", ".555....."}
};
static void wheel(int x, int y, int rear, int t) {
  if (rear) {
    pk_art(PK_ART(TYRE),x-4,y-4,0);
    pk_dot(x-2+t,y-3,LCD1); pk_dot(x+2-t,y+2,LCD3);
  } else pk_art(PK_ART(SMALL),x-3,y-3,0);
}
static void rider(int x, int y, int dx, int dy, int frame) {
  int f = dx < 0 ? PK_FLIP_X : 0;
  int won = g.sweep > 0, bump = g.hurt > 12;
  int bob = bump ? 2 : g.speed ? -(frame==1) : -(pk.frame/36%2);
  int back = !won && dy <= -3, profile = !won && (dx >= 3 || dx <= -3);
  int scarf = dx < 0 ? 1 : -1;
  y += bob;
  pk_art((PkArt){TAIL[frame],4},x-4+scarf*7,y-6-dy/2,scarf>0 ? PK_FLIP_X : 0);
  pk_art(PK_ART(JACKET),x-4,y-5,0);
  int xx = won ? x : x + dx/3;
  pk_box(xx-3,y-12,7,1,LCD5);
  pk_art(back ? PK_ART(BACK) : profile ? PK_ART(PROFILE) : PK_ART(FACE),xx-5,y-11,f);
  if (!back && (bump || pk.frame%194 >= 186 || won)) {
    int eye = profile ? xx+(dx<0?-2:2) : xx-2;
    pk_box(eye-1,y-10,3,1,SKIN); pk_box(eye-1,y-9,3,1,LCD5);
    if (!profile) { pk_box(xx+1,y-10,3,1,SKIN); pk_box(xx+1,y-9,3,1,LCD5); }
  }
  if (won) {
    int t = SWEEP - g.sweep;
    if (t < 18) pk_art(PK_ART(HAT),x-7-t,y-19-t*(25-t)/9,0);
    int lift = t < 22 ? (22-t)*2 : t < 32 ? (t-22)*(32-t)/8 : 0;
    if (t >= 14) pk_art(PK_ART(CROWN),xx-7,y-20-lift,0);
  } else pk_art(PK_ART(HAT),x-7,y-19+back-(bump?3:0),0);
  for (int i = -1; i <= 1; i+=2) {
    if (profile && dx*i < 0 && !won) continue;
    int a = x + dx - (dy*i*5)/4, b = y-3 + (dy*2 + dx*i)/4;
    if (won) { a = x + i*7; b = y-8; }
    pk_line(x+dx/2-i*dy/2,y-2,a,b,LCD5);
    pk_disc(a,b,2,LCD5); pk_disc(a,b,1,CREAM);
  }
}

static void mower(void) {
  int index = pk_round(g.a*8/PI);
  float dx = pk_cos(index*PI/8), dy = pk_sin(index*PI/8);
  int x = pk_round(g.x), y = pk_round(g.y);
  int fx = x + pk_round(dx*6), fy = y + pk_round(dy*5);
  int rx = x - pk_round(dx*5), ry = y - pk_round(dy*4);
  int frame = g.speed && !g.sweep ? (int)(g.travel*.42f)%3 : 0;
  int f = dx < -.2f ? PK_FLIP_X : 0;
  static const int shadow[] = {5,8,9,10,11,11,11,11,10,10,9,8,6,3};
  for (int j = 0; j < 14; ++j) pk_dim(x+1-shadow[j],y+j-4,2*shadow[j],1);
  if (g.boost) {
    for (int i = -1; i <= 1; i += 2) {
      int a = x - pk_round(12*i*dy), b = y + pk_round(12*i*dx);
      pk_line(x,y+1,a,b+1,NAVY); pk_line(x,y,a,b,BLUE);
      pk_line(x,y-1,a,b-1,AQUA);
      pk_disc(a,b,2,NAVY); pk_disc(a,b,1,AQUA);
      twinkle(a,b-1);
      for (int j = 0; j < 3; ++j) {
        int d = (pk.frame + j*7)%16, w = (6+2*j)*i;
        int u = x - pk_round(dx*(d+5)+dy*w), v = y - pk_round(dy*(d+5)-dx*w);
        pk_line(u,v,u-pk_round(4*dx),v-pk_round(4*dy),j==1 ? CREAM : AQUA);
      }
    }
  }
  pk_art(PK_ART(DECK),x-8,y-4,0);
  for (int i = -1; i <= 1; i += 2) {
    wheel(rx-pk_round(5*dy*i),ry+pk_round(3*dx*i),1,frame);
    wheel(fx-pk_round(5*dy*i),fy+pk_round(3*dx*i),0,frame);
  }
  // A raised seat and the hood hide the tyres on the far side.
  pk_box(rx-4,ry-6,9,6,LCD5);
  pk_box(rx-3,ry-5,7,4,NAVY);
  PkArt hood = dy > .8f ? PK_ART(HOOD_S) : dy < -.8f ? PK_ART(HOOD_N) :
               dy > .2f ? PK_ART(HOOD_SE) : dy < -.2f ? PK_ART(HOOD_NE) : PK_ART(HOOD_E);
  if (dy < .2f) pk_art_mid(hood,fx,fy-3,f);
  if (dy < -.8f) {
    pk_box(rx-6,ry-2,13,4,LCD5);
    pk_box(rx-5,ry-1,11,2,BLUE);
    pk_box(rx-4,ry,8,1,NAVY);
    pk_dot(rx-5,ry-1,AQUA); pk_dot(rx+5,ry-1,AQUA);
  }
  rider(rx,(int)pk_maxf(ry-1,31),pk_round(dx*4),pk_round(dy*4),frame);
  if (dy >= .2f) pk_art_mid(hood,fx,fy-3,f);
  if (g.safe && pk.frame/8%2) twinkle(x+8,y-10);
}


static const char *const GRASS[] = {
  "....5...5", "5..515.54", "45.415542", "525424424", ".4242244.", ".542245..", "..5555..."
};
static const char *const BOLT[] = {
  "...5555.", "..5wy5..", "..5y5...", ".5yy555.", "5wyyyy5.", "555yy5..", "..5y5...", ".5y5....", ".55....."
};
static void hud(void) {
  pk_hud(0,0,(g.clock+59)/60);
  pk_art(PK_ART(GRASS),32,2,0);
  int n = 100*g.cut/g.total;
  pk_box(43,2,52,7,LCD5);
  pk_box(44,3,50,5,LCD3);
  pk_box(44,3,n/2,5,LEAF);
  pk_box(44,3,n/2,2,LCD0);
  if (n < 30) pk_box(59,3,1,5,LCD1);
  if (n < 60) pk_box(74,3,1,5,LCD1);
  pk_box(89,2,1,7,GOLD);
  if (g.timeUp) {
    int y = 12 + g.timeUp/8;
    pk_box(2,y-2,24,11,LCD5);
    pk_sign(5,y,'+',GOLD); pk_num(11,y,g.seconds,GOLD);
  }
  pk_num_right(114,2,n,LCD5); pk_sign(116,2,'%',LCD5);
  pk.charge = g.boost ? (float)g.boost/TURBO : (float)g.charge/FULL;
  int charge = (int)(22*pk.charge);
  pk_box(132,2,24,7,LCD5);
  pk_box(133,3,22,5,LCD3);
  pk_box(133,3,charge,5,g.boost ? AQUA : GOLD);
  pk_box(133,3,charge,1,CREAM);
  pk_art(PK_ART(BOLT),125,g.charge==FULL ? pk.frame/12%2 : 1,0);
}

static void clippings(void) {
  for (int i = 0; i < CLIPS; ++i) {
    Clip *c = &g.clip[i];
    if (c->z <= 0) continue;
    int x = pk_round(c->x), y = pk_round(c->y-c->z);
    int j = (i+pk.frame/4)%3-1, k = c->vx>0 ? 1 : -1;
    pk_dot(x,y+1,LCD4);
    pk_dot(x,y,c->ink);
    pk_dot(x+k,y+j,c->ink);
    if (i%3 == 0) {
      pk_dot(x+k,y+j+1,LEAF); pk_dot(x+2*k,y+j,LCD0);
    }
  }
}

static void effects(void) {
  pk_bits_draw(0,0);
  if (g.sweep) {
    int t = SWEEP-g.sweep;
    if (t < 44) {
      for (int j = 0; j < 9; ++j) {
        int x = side(t*5 - (j*7+t)%22), y = 30+10*j;
        if (x >= LEFT && x <= RIGHT && g.turf[y][x] < 2) twinkle(x,y);
      }
    }
    if (t >= 32) for (int i = 0; i < 3; ++i) {
      int age = t-32-i*13, lit = i < g.stars && age >= 0;
      int y = (i == 1 ? 50 : 55) + (pk.frame/12+i)%2;
      int x = 70+i*20;
      if (lit && age < 12) y -= age*(12-age)/7;
      pk_art(PK_ART(STAR),x,y+1,PK_FLASH(LCD5));
      pk_art(PK_ART(STAR),x,y,lit ? 0 : PK_FLASH(LCD3));
      if (lit && age%24 < 7) twinkle(x+11,y+1);
    }
  }
  for (int i = 0; i < POPS; ++i) {
    const Pop *p = &g.pop[i];
    if (p->time <= 0) continue;
    int n = p->points < 0 ? -p->points : p->points;
    int w = n >= 1000 ? 30 : n >= 100 ? 24 : n >= 10 ? 18 : 12;
    int x = pk_clamp(p->x-w/2,2,PK_W-w-2), y = pk_maxf(12,p->y-12-(48-p->time)/3);
    char sign = p->points < 0 ? '-' : '+';
    for (int k = -1; k <= 1; ++k) for (int j = -1; j <= 1; ++j) {
      pk_sign(x+j,y+k,sign,LCD5); pk_num(x+6+j,y+k,n,LCD5);
    }
    pk_sign(x,y,sign,p->ink); pk_num(x+6,y,n,p->ink);
  }
}

static void draw(void) {
  field();
  holes();
  reward();
  clippings();
  if (!g.cat.leap) tabby();
  mower();
  if (g.cat.leap) tabby();
  effects();
  hud();
}

const PkGame pk_lawn_king = {
  "lawn-king", "LAWN KING", "Give it gas and mow 90% of the lawn in time.", PK_WHEEL,
  .right = { PK_A, "BOOST", "boost", 1 },
  .start = start, .step = step, .draw = draw, .bot = bot
};
