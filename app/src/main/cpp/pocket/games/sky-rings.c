// SKY RINGS. One unit of distance is the flight from one hoop to the next.
#include "../pocket.h"

enum { OPEN, STACKS, ARCH, BALLOON, GULL };
enum { RECHARGE = 225, TRAIL = 12 };

typedef struct { float x, y; } Point;
typedef struct {
  Point center, guest;
  float phase;
  int drift, coast, visitor, side;
} Gate;

typedef struct {
  Gate line[3];
  float angle, gap, miles, pace, power, prop;
  int direction, count, ticks, time, chain, pause, safe, boost, reload, press;
  Point craft, tilt, trail[TRAIL], stick;
  int hit, pop, value, doubled, shine;
  Point label, caught, passed, escape;
  int radius, behind;
  float out;
} Flight;
static Flight g;

static float square(float a) { return a * a; }
static float distance(Point a, Point b) { return pk_sqrt(square(a.x - b.x) + square(a.y - b.y)); }
static float level(void) { return pk_minf(1, (float)g.ticks / (105 * PK_FPS)); }
static int size(void) { return 33 - pk_round(6 * level()); }
static int horizon(void) { return 56 - pk_round(g.craft.y * .18f); }
static int sea(int x) { return horizon() - pk_round((x - 96) * g.tilt.x * .064f); }
static Point plane(void) {
  float y = 74 + g.craft.y * .48f;
  if (pk.demo && y > 69) y = 69 + (y - 69) * .48f;
  return (Point){96 + g.craft.x * .54f, y + 1.1f * pk_sin(g.ticks * .078f)};
}

// Project from a chase camera. At the wing, a pixel of error is a pixel of travel.
static float scale(float z) { return 1 / (1 + z * (1.45f + .78f * z)); }
static Point project(Point p, float zoom) {
  Point a = plane();
  // Ease the centre into place ahead of the rim, so the last correction is always small.
  float approach = zoom * (1.86f - .86f * zoom);
  return (Point){pk_mix(96 - g.craft.x * .10f, a.x, approach) + (p.x - g.craft.x) * approach,
                 pk_mix(horizon() - 6, a.y, approach) + (p.y - g.craft.y) * approach};
}

static Point target(int i) {
  Gate gate = g.line[i];
  Point p = gate.center;
  if (gate.drift && g.ticks > 20 * PK_FPS) {
    float wind = pk_minf(1, (g.ticks - 20 * PK_FPS) / 90.0f);
    float t = gate.phase + g.ticks * (.023f + .014f * level());
    p.x += wind * (7 + 6 * level()) * pk_sin(t);
    p.y += wind * 8 * pk_cos(t);
  }
  return p;
}

static Point visitor(int i) {
  Gate gate = g.line[i];
  Point p = gate.guest;
  float t = gate.phase + g.ticks * .045f;
  if (gate.visitor == GULL) {
    p.x += gate.side * 46 * (g.gap + i - .45f);
    p.y += 5 * pk_sin(t * 1.8f);
  } else {
    p.x += 5 * pk_cos(t * .6f);
    p.y += 7 * pk_sin(t);
  }
  return p;
}

static Gate make_gate(Point last) {
  static const Point first[] = {{36,-29},{76,-39},{83,-7},{52,22},{3,39},{-50,20},{-80,-19},{-57,-49}};
  int n = g.count++;
  Gate a = {.phase = 6.28f * pk_unit(), .side = pk_range(0, 1) ? 1 : -1};
  if (n < 8) {
    a.center = first[n];
    a.center.x *= g.direction;
  } else {
    // Bend the route in broad arcs. Bound each change even when the arc reverses.
    g.angle += (.62f + .42f * level() + .18f * pk_unit()) * g.direction;
    if (n % 7 == 5 && pk_chance(.6f)) g.direction = -g.direction;
    float x = (76 + 17 * pk_unit()) * pk_sin(g.angle);
    float y = -6 - 51 * pk_cos(g.angle) + 4 * pk_sin(g.angle * 1.8f);
    a.center.x = pk_toward(last.x, x, 56 + 23 * level());
    a.center.y = pk_toward(last.y, y, 35 + 12 * level());
  }
  if (n >= 4 && n % (g.ticks < 38 * PK_FPS ? 3 : 2) == 1) {
    a.visitor = n % 4 == 3 ? GULL : BALLOON;
    // Leave a lane between the previous ring and this one.
    a.guest.x = pk_mix(last.x, a.center.x, .55f) + (42 - 12 * level()) * a.side;
    a.guest.y = pk_mix(last.y, a.center.y, .55f) + 16 * pk_sin(a.phase);
  }
  // Start the scenery two gates out so even a boosting pilot can plan a route.
  if (g.ticks >= 76 * PK_FPS && n % 3 == 0) a.coast = ARCH;
  else if (g.ticks >= 41 * PK_FPS && n % 3 == 2) a.coast = STACKS;
  a.drift = !a.coast && (n % 3 || g.ticks >= 56 * PK_FPS);
  return a;
}

static void start(void) {
  g = (Flight){0};
  g.time = 40 * PK_FPS;
  g.gap = .52f;
  g.direction = pk_range(0, 1) ? 1 : -1;
  g.angle = -.62f * g.direction;
  for (int i = 0; i < 3; ++i) g.line[i] = make_gate(i ? g.line[i-1].center : g.craft);
  for (int i = 0; i < TRAIL; i++) g.trail[i] = plane();
}

static void popup(Point pos, int value, int gold) {
  g.label = pos;
  g.value = value;
  g.doubled = gold;
  g.pop = 40;
}

static void bump(void) {
  if (g.safe) return;
  Point p = plane();
  if (g.chain) popup(p, -g.chain, 0);
  else g.pop = 0;
  g.chain = 0;
  g.safe = 120;
  g.pause = 4;
  g.hit = 15;
  pk_burst(p.x, p.y, 17, 1.8f, RED, CREAM);
  pk_sound(S_HURT);
  pk_buzz(PK_HEAVY);
}

static void collect(Point at, float error) {
  // Pocket has fixed voices. Step up the attack pitch and crown the seventh with a chime.
  static const int note[] = {S_BOUNCE, S_JUMP, S_MOVE, S_SELECT, S_GEM, S_COIN, S_TICK};
  g.chain++;
  g.time += 90;
  int gold = g.chain >= 7;
  int value = (100 + pk_round(10 * g.power) * 5 + (g.boost ? 50 : 0) + (error < 10 ? 40 : 0)) * (1 + gold);
  pk_add(value);
  popup(plane(), value, gold);
  g.shine = 21;
  g.caught = at;
  g.radius = size();
  g.pause = 2;
  for (int k = -1; k <= 1; k += 2)
    pk_burst(at.x + k * (g.radius - 3), at.y, 8, 1.45f, gold ? GOLD : AQUA, CREAM);
  pk_sound(note[gold ? 6 : g.chain - 1]);
  if (gold) pk_sound(g.chain == 7 ? S_POWER : S_GEM);
  pk_buzz(error < 10 || g.chain == 7 ? PK_MEDIUM : PK_LIGHT);
}

// The wing has already cleared this object. Its last few frames are purely scenery.
static void pass(int kind, Point pos) {
  Point a = plane();
  float d = pk_maxf(1, distance(pos, a));
  g.behind = kind;
  g.out = 0;
  g.passed = pos;
  g.escape = (Point){(pos.x - a.x) / d, (pos.y - a.y) / d};
}

static void cross(void) {
  Point p = target(0);
  float d = distance(p, g.craft);
  int r = size(), rock = g.line[0].coast;
  float x = pk_absf(g.craft.x - p.x), y = g.craft.y - p.y;
  if (rock) pass(rock, project(p, 1));
  if (d < r - 3) {
    collect(project(p, 1), d);
  } else if (rock && ((x > r + 12 && x < r + 31 && y > -r + 7)
             || (rock == ARCH && x < r + 23 && y < -r - 9 && y > -r - 18))) {
    bump();
  } else {
    if (d < r + 12) {
      pk_add(20);
      popup(plane(), 20, 0);
      pk_sound(S_MOVE);
      pk_buzz(PK_LIGHT);
      Point edge = project(p, 1);
      pk_burst(edge.x, edge.y, 7, .95f, AQUA, CREAM);
    } else if (g.chain) {
      popup(plane(), -g.chain, 0);
      pk_sound(S_HIT);
      pk_buzz(PK_LIGHT);
    }
    g.chain = 0;
  }
  g.line[0] = g.line[1];
  g.line[1] = g.line[2];
  g.line[2] = make_gate(g.line[1].center);
  g.gap += 1;
}

static float axis(float v) {
  float u = pk_clamp((pk_absf(v) - .055f) / .565f, 0, 1);
  return v < 0 ? -u : u;
}

static void step(const PkPad *in) {
  if ((in->pressed & PK_Y) || (!g.ticks && (in->keys & PK_Y))) g.press = 6;
  if (g.pause) { --g.pause; return; }
  g.ticks++;
  pk_bits_step();
  if (g.pop) g.pop--;
  if (g.hit) g.hit--;
  if (g.safe) g.safe--;
  if (g.shine) g.shine--;
  if (g.reload) g.reload--;
  if (g.boost) g.boost--;
  if (g.press && !g.reload) {
    g.boost = 52;
    g.reload = RECHARGE;
    g.press = 0;
    pk_sound(S_WHOOSH);
    pk_buzz(PK_MEDIUM);
  }
  if (g.press) g.press--;
  g.power = pk_mix(g.power, pk_clamp(in->throttle, 0, 1), .15f);
  g.pace = (1 + .57f * g.power + .07f * level() + (g.boost ? .68f : 0)) / 187;
  g.prop += .37f + g.pace * 46;
  if (g.prop >= 12) g.prop -= 12;
  g.miles += g.pace;
  g.gap -= g.pace;
  if (g.behind && (g.out += g.pace / .28f) >= 1) g.behind = OPEN;

  g.tilt.x = pk_mix(g.tilt.x, axis(in->roll), .26f);
  g.tilt.y = pk_mix(g.tilt.y, -axis(in->pitch), .26f);
  g.craft.x += g.tilt.x * 2.25f;
  g.craft.y += g.tilt.y * 1.82f;
  Point p = target(0);
  if (g.gap < .36f && distance(p, g.craft) < size() + 2) {
    float pull = .022f * (1 - g.gap / .36f);
    g.craft.x = pk_mix(g.craft.x, p.x, pull);
    g.craft.y = pk_mix(g.craft.y, p.y, pull);
  }
  g.craft.x = pk_clamp(g.craft.x, -118, 118);
  g.craft.y = pk_clamp(g.craft.y, -80, 70);
  for (int i = TRAIL - 1; i > 0; i--) g.trail[i] = g.trail[i-1];
  g.trail[0] = plane();

  if (g.line[0].visitor && g.gap < .45f) {
    Point h = visitor(0);
    int bird = g.line[0].visitor == GULL;
    float near = square((h.x - g.craft.x) / (bird ? 12 : 14))
               + square((h.y - g.craft.y) / (bird ? 7 : 17));
    if (near < 1) bump();
    else {
      pass(g.line[0].visitor, project(h, 1));
      if (near < 3 && !g.safe) {
        pk_add(15);
        popup(plane(), 15, 0);
        pk_burst(g.passed.x, g.passed.y, 5, .9f, AQUA, CREAM);
        pk_sound(S_MOVE);
        pk_buzz(PK_LIGHT);
      }
    }
    g.line[0].visitor = 0;
  }
  if (g.gap <= 0) cross();
  if (--g.time <= 0) pk_over();
  else if (g.time <= 5 * PK_FPS && g.time % PK_FPS == 0) pk_sound(S_TICK);
}

// The cloud shelf, distant headlands and little things down on the water.
static const char *const CUMULUS[] = {
  "..................wwwwww...........................",
  "................www0000000.........................",
  "..............www00000000000.......................",
  ".............ww00000000000000......................",
  ".........wwww0000000000000000....wwww..............",
  ".......ww000000000000000000000.ww000000............",
  "......w000000000000000000000000000000000...........",
  "......00000000000000000000000000000000000..........",
  "...www00000000000000000000000000000000000..wwwww...",
  ".ww00000000000000000000000000000000000000000000000.",
  "000000000000000000111100000000001000000000000000000",
  ".....11111111111111111111000001111111111111........",
  ".........2222222222.............222222.............",
  "..222................2222222......................."
};

static const char *const TUFT[] = {
  "..........wwww............",
  "........ww00000...........",
  ".......w00000000..........",
  "...wwww00000000000000.....",
  ".ww00000000000000000000...",
  "00000000000000000000000000",
  "....111111111111111111....",
  "......2222222222.........."
};

static const char *const RIPPLE[] = {
  ".......0000........",
  "....0011111100.....",
  "1111122222333311111",
  "..........333333..."
};

static const char *const REEF[] = {
  "....33.......",
  "...3gg3.33...",
  ".33344333443.",
  "4000000000014",
  ".44444444444."
};

static const char *const KEY[] = {
  "............................33.........",
  "........33333.....33.....333gg43.......",
  ".......3gggg343.33gg433.3g3gg334.......",
  ".....33gg3333343ggg333334334444443.....",
  "....3gg3343444443334444444444300043....",
  "...334440000044444440001110000000143...",
  "..30000000000000000000000000001111143..",
  ".3000000011000000001111111111111333343.",
  "433111111111111111111111111133334444444",
  ".4433333344333333333433444444444444433.",
  "...44334334444333334444444444444444....",
  ".....444444444444444444444444444......."
};

static const char *const PALM[] = {
  "..3333.......333..",
  ".3gggg43...33gg43.",
  "3gg3ggg43.3ggg344.",
  ".3..433g43gg34..4.",
  ".....33g444433333.",
  "...33ggg44gggggg43",
  "..3gg334344433ggg4",
  ".3g34..3g4.34.43g4",
  ".34....3g4.34...44",
  ".4.....344.334...4",
  ".......44..414....",
  "...........424....",
  "..........4124....",
  "..........424.....",
  ".........4124.....",
  ".........4234.....",
  "........41234.....",
  ".......442334....."
};

static const char *const TOWER[] = {
  ".........4...............",
  ".........4...............",
  "........4b4..............",
  ".......4bbn4.............",
  "......4bbnnn4............",
  ".....444444444...........",
  "......4wy4y4.............",
  "......4yy4o4.............",
  ".....444444444...........",
  ".....41000234............",
  "......4ww024.............",
  "......4ww034.............",
  "......4ww324.............",
  "......4ww024.............",
  ".....4www0024............",
  ".....4ww00024............",
  ".....4bbbnnn4............",
  ".....4bbnnnn4............",
  ".....4bnnnnn4............",
  ".....4ww00324............",
  ".....4ww00324............",
  "....4www000124...........",
  "....4www000124...44444...",
  "....4www000124..4bbbb44..",
  "....4www000124.4bbbnnn44.",
  "....4www0001244bbnnnnnn44",
  "...4www344001244444444444",
  "...4www44400124w01ww3124.",
  "...4www44400124w41ww4124.",
  "..44444444444444444444444"
};

static const char *const DINGHY[] = {
  "....4....",
  "...04....",
  "..0040...",
  ".000410..",
  ".0004100.",
  "444444444",
  ".4333334."
};

static const char *const SLOOP[] = {
  ".........4..........",
  "........34..........",
  "........34.4........",
  ".......314.04.......",
  "......3014.004......",
  "......3014.004......",
  ".....30014.0004.....",
  "....3w0014.00014....",
  "...3ww0014.000014...",
  "..3www0014.0000014..",
  "..33333334.33333334.",
  ".........4..........",
  "44444444444444444444",
  ".400000000011122234.",
  "..4333333333344444..",
  "...44444444444444..."
};

static const char *const RISE[] = {
  "..............444444...",
  "............44baaaab44.",
  "...........4baabbbbbb44",
  "..........4babbbbbbbbn4",
  ".........4babbbbbb4bbn4",
  "........4babbbbbb45bn04",
  "........4bbbbbbbbbbn004",
  ".......4bbbbbbbbbnww04.",
  ".......4bbbbbb4b0ww04..",
  "......4bbbbbbnb40ww04..",
  ".....4bbbbbbnnb40004...",
  "...44nbbbbn00nn4004....",
  "..4bnbbbn000044404.....",
  ".4bbnbbn00000444.......",
  ".4bnnbn004444..........",
  ".44nbn044..............",
  "...4bn4................",
  "..4bnb4................",
  ".4bb44.................",
  ".444..................."
};

static const char *const BREACH[] = {
  "................444444444....",
  ".............444baaaaaabb44..",
  "...........44baabbbbbbbbbbn4.",
  ".........44baabbbbbbbbbbbbbn4",
  "..44....4bbabbbbbbbbbbbbbbbn4",
  ".4bb4..4bbbbbbbbbbbbbb45bbbn4",
  "..4bn44bbbbbbbbbbbbbbb55bbbn4",
  "..4nbbbbbbbbbbbbbbbbbbbbbbn4.",
  ".4bbnbbbbbbbn4bbbn4bbnnnnw04.",
  "4bbb44nbbbbn0nbbbn4wwwwww04..",
  "4444..4nnnn00nbbn4ww0w0w04...",
  ".......4400ww4nn40w0w0w04....",
  ".........440004400000044.....",
  "...........44444444444......."
};

static const char *const DUNK[] = {
  "..44..444..............",
  ".4bb44bab4.............",
  "..4bbbb44..............",
  "...4nbb4...............",
  "....4nbb44444444.......",
  "....4nbbbbbaaaab44.....",
  ".....4nbbbbabbbbbn44...",
  ".....4nbbbbbbbbbbbb44..",
  "......4nbbbbnbbbbbbbn4.",
  ".......4n0nbn4bbbbbbbn4",
  "........40nbb4bbbbbbbn4",
  "........40nnb4bb55bbbn4",
  ".........4044bbb45bbbn4",
  ".........40w0nnbbbbbn4.",
  "..........40www0nnnn4..",
  "...........40w0ww004...",
  "............4400044....",
  "..............444......"
};

static float wrap(float t) { return t - pk_floor(t); }

static void sparkle(int x, int y, int length, int ink) {
  pk_box(x - length, y, length * 2 + 1, 1, ink);
  pk_box(x, y - length, 1, length * 2 + 1, ink);
}

static void sky(void) {
  pk_clear(LCD1);
  int sun = 143 - pk_round(g.craft.x * .09f);
  int sy = 32 - pk_round(g.craft.y * .08f);
  pk_disc(sun, sy, 12, LCD0);
  pk_disc(sun, sy, 10, CREAM);
  pk_box(sun - 11, sy + 5, 22, 1, LCD1);
  pk_box(sun - 12, sy + 8, 24, 1, LCD1);

  for (int i = 0; i < 5; i++) {
    int x = pk_round(264 * wrap(.205f + i * .21f - g.ticks * .00014f - g.craft.x * .00072f)) - 54;
    int y = 16 + (12 * i + 8) % 18 - pk_round(g.craft.y * .1f);
    pk_art((i == 0 || i == 3) ? PK_ART(CUMULUS) : PK_ART(TUFT), x, y, i & 1);
  }

  // The high cliffs are at the sides, leaving open sky at the vanishing point.
  static const int ridge[] = {6,9,15,16,11,12,9,3,1,0,0,3,4,1,0,0,0,0,3,7,6,8,13,11,4,3,7,6};
  for (int x = 0; x < PK_W; x++) {
    int h = sea(x), u = (x + 10 + pk_round(g.craft.x * .07f)) & ~1;
    int k = u / 8;
    int tall = pk_round(pk_mix(ridge[k], ridge[k+1], (u & 7) * .125f));
    pk_box(x, h - 4, 1, 4, LCD0);
    if (tall) {
      pk_box(x, h - tall, 1, tall, LCD2);
      int cliff = ridge[k] > ridge[k+1] ? tall * 3 / 4 : tall * 2 / 5;
      pk_box(x, h - cliff, 1, cliff, LCD3);
      if ((u % 18) < 4 && tall > 7) pk_box(x, h - cliff, 1, 2, LCD2);
      if (tall > 6 && (u % 16) < 6) pk_box(x, h - tall + 1, 1, 1, LCD1);
    }
    pk_box(x, h, 1, 1, LCD0);
    pk_box(x, h + 1, 1, 4, LCD1);
    pk_box(x, h + 5, 1, PK_H - h, LCD2);
  }
}

static void water(void) {
  // Crests spread out and speed up as they come under the wings.
  for (int i = 0; i < 19; i++) {
    float t = wrap(i / 19.0f + g.miles * .26f);
    float d = 3 + 92 * t * t;
    int len = 3 + pk_round(t * t * 19);
    for (int j = -2; j <= 2; j++) {
      int phase = i * 23 + j * 13 + 39;
      float lane = j * 47 + phase % 39 - 20;
      int x = pk_round(96 + (lane - .22f * g.craft.x) * (.9f + t * .52f));
      if (x < -28 || x > 210) continue;
      int y = sea(x) + pk_round(d);
      if (t > .57f && phase % 4 == 1) {
        pk_art(PK_ART(RIPPLE), x, y - 2, i % 2);
      } else if (phase % 3 == 0) {
        pk_box(x, y, len, 1, LCD3);
        pk_box(x - len / 3, y - 1, len * 2 / 3, 1, LCD0);
        pk_box(x + len, y + 1, len / 2, 1, LCD3);
      } else {
        pk_box(x, y, len, 1, LCD1);
        if (t > .38f) pk_box(x + len + 2, y + 1, len / 2, 1, LCD1);
      }
    }
    int ref = 143 - pk_round(g.craft.x * .09f);
    int x = ref + pk_round((7 + t * 14) * pk_sin(i * 34 + g.ticks * .046f));
    int y = sea(x) + pk_round(d);
    pk_box(x - 4, y, 10 - len / 3, 1, i % 3 ? LCD0 : CREAM);
    if ((g.ticks / 6 + i) % 18 == 0) sparkle(x, y, 1, CREAM);
  }
}

static void island(float t, int side, int tower) {
  float s = .16f + t * t * 2.55f;
  float bank = pk_maxf(0, t - .72f);
  int x = pk_round(96 + s * (side * 65 - .29f * g.craft.x) + side * 1050 * bank * bank);
  int y = sea(x) + pk_round(s * (38 + .115f * g.craft.y));
  if (x < -60 || x > PK_W + 60 || y > 186) return;
  if (s < .38f) {
    pk_art(PK_ART(REEF), x - 6, y - 5, 0);
    pk_box(x - 7, y, 15, 1, LCD0);
    return;
  }
  int w = pk_round(22 * s);
  int blink = pk_round(2 * pk_sin(g.ticks * .063f + side));
  pk_box(x - w, y - 3, w * 2, 2, LCD0);
  pk_box(x - w + 3, y - 1, w * 2 - 5, 2, LCD3);
  pk_box(x - w + 7, y + 1, w * 2 - 14, 1, LCD0);
  pk_box(x - w / 2 + blink, y + 3, w, 1, LCD3);
  if (w > 16) {
    pk_box(x - w / 3 - blink, y + 5, w / 2, 1, LCD3);
    pk_box(x - w - blink, y + 2, w / 4, 1, LCD0);
    pk_box(x + w / 2 + blink, y + 4, w / 3, 1, LCD1);
  }
  int base = y - pk_round(7 * s);
  if (tower) {
    pk_art_zoom(PK_ART(TOWER), x + s, base, s, 0);
    if (g.ticks % 140 < 24) sparkle(x - pk_round(s * 3), base - pk_round(23 * s), 2, CREAM);
  } else {
    pk_art_zoom(PK_ART(PALM), x + 7 * s, base, s * .84f, PK_FLIP_X);
    pk_art_zoom(PK_ART(PALM), x - 8 * s, base, s * 1.28f, 0);
  }
  pk_art_zoom(PK_ART(KEY), x, y, s, 0);
}

static void whale(void) {
  int age = (g.ticks + 642) % 675;
  if (age >= 158) return;
  int flip = g.ticks / 675 % 2;
  int dir = flip ? -1 : 1;
  int course = 96 - pk_round(g.craft.x * .12f);
  int x = course + dir * (age / 3 - 68);
  int y = sea(x) + 37 + age / 14;
  float t = pk_clamp((age - 10) / 104.0f, 0, 1);
  int h = pk_round(t * (1 - t) * 116);
  if (h > 0) {
    PkArt body = t < .30f ? PK_ART(RISE) : t < .71f ? PK_ART(BREACH) : PK_ART(DUNK);
    if (body.h > h) body.h = h; // clip the lower rows to the waterline
    pk_art(body, x - pk_art_w(body) / 2, y - h, flip);
    if (age >= 40 && age < 82) {
      float u = (age - 40) / 42.0f;
      for (int i = -2; i <= 2; i++) {
        int dy = pk_round(u * (1 - u) * (48 - 3 * i * i));
        pk_box(x + 4 * dir + pk_round(i * u * 6), y - h - dy, 2, 2, CREAM);
      }
    }
  }
  int splash = age < 74 ? age - 7 : age - 91;
  if (splash >= 0) {
    int sx = course - dir * (age < 74 ? 62 : 31);
    int wide = 3 + splash / 3;
    pk_box(sx - wide, y, wide * 2, 2, LCD0);
    pk_box(sx - wide / 2, y + 3, wide, 1, LCD1);
    pk_box(sx - wide + 3, y + 2, wide, 1, LCD3);
    for (int i = -3; i <= 3; i++) {
      float u = splash / (36.0f + (i * i % 3) * 14);
      if (u < 1) pk_box(sx + pk_round(i * 6 * u), y - pk_round(u * (1 - u) * (65 - 4 * i * i)), 2, 3, CREAM);
    }
  }
}

static void world(void) {
  sky();
  water();
  for (int near = 0; near <= 1; near++) {
    for (int side = -1; side <= 1; side += 2) {
      float t = g.miles * .14f + (side > 0 ? .485f : .54f);
      for (int j = 0; j < 2; j++) {
        float v = wrap(t + .5f * j);
        if ((v >= .5f) == near) island(v, side, side < 0 ? !j : j);
      }
    }
  }
  for (int i = 0; i < 2; i++) {
    float t = wrap(g.miles * .18f + (i ? .2f : .66f));
    float s = .32f + t * t * 1.9f;
    int x = pk_round(96 + s * ((i ? -1 : 1) * 42 - g.craft.x * .33f) + 8 * pk_sin(g.ticks * .008f));
    int y = sea(x) + pk_round(58 * s + pk_sin(i + g.ticks * .085f));
    int w = pk_round(10 * s);
    pk_box(x - w, y - 1, w * 2, 1, LCD0);
    pk_box(x - w / 2, y + 1, w, 1, LCD3);
    if (s < .52f) pk_art(PK_ART(DINGHY), x - 4, y - 7, i);
    else pk_art_zoom(PK_ART(SLOOP), x, y, s, i);
  }
  whale();
}

// Three cut wing shapes give five banks without rotating a painted wing.
static const char *const WING[] = {
  "......5555555555555555555555555555555......",
  "...555wwwwwwwwwwwwwwwwwwwwwwwwwwwwwww555...",
  ".55wwybbywyyyyyyyyyyyyyyyyyyyyyyyywyybbyw55",
  "5wyyyynnyyyyyyyyyyyyyyyyyyyyyyyyyyynnyyyyy5",
  "5oyyyynnwyyyyyyyyyyyyyyyyyyyyyyyyywnnyyyyo5",
  ".5ooyynnwyyyoooyyyyyyyyyyyyyoooyyywnnyyoo5.",
  "..555ooonooooookoooooooooookoooooonooo555..",
  ".....555555555555555555555555555555555....."
};

static const char *const LEAN[] = {
  "....555555................................",
  "..55wwbbw455555...........................",
  ".5wyyynnywwwwww55555......................",
  "5wyyyynnyyyyyyywwwww55555.................",
  "5oyyynnwyyyyyyyyyyyywwwww55555............",
  ".55oynnwyyyyyyyyyyyyyyyyywwwww55555.......",
  "...55ooyyyyoooyyyyyyyyyyyyyyyywwwyb5555...",
  ".....555ooooooyyyyyyyyyyyyyyyyyyywnnyww55.",
  "........55555ooooooyyyyyyyyyyyyyywnnyyyyw5",
  ".............55555oooooyyyyoooyyynnyyyyyy5",
  "..................55555oooooooyywnnyyyyyo5",
  ".......................55555oooowbbyooo55.",
  "............................55555oooo55...",
  ".................................5555....."
};

static const char *const DIVE[] = {
  "...555................................",
  ".55www55..............................",
  "5wyyyybb55............................",
  "5wyyynnbww55..........................",
  "5yyynnyyyyyw55........................",
  ".5oynbwyyyyyyw55......................",
  "..5oyyyyyyyyyyyw55....................",
  "...55oyyyyyyyyyyyw55..................",
  ".....55oyyyyyyyyyyyw55................",
  ".......55ooyyyyyyyyyyw55..............",
  ".........55ooyyyyyyyyyyw55............",
  "...........55ooyyyyyyyyyyw55..........",
  ".............55ooyyyyyyyyyyw55........",
  "...............55ooyyyyyyyyyyw55......",
  ".................55ooyyyyyyyyyyw55....",
  "...................55ooyyyyyyyynnb55..",
  ".....................55ooyyyywnnyyyw5.",
  ".......................55ooyynnyyyyyy5",
  ".........................55oonnyyyyyy5",
  "...........................55oyyyyyyo5",
  ".............................55oooo55.",
  "...............................5555..."
};

static const char *const BUCKLED[] = {
  ".5555.................................5555.",
  "5wyyy55.............................55yyyo5",
  "5wyyynb55.........................55bnyyyo5",
  "5oyyynnyw5555.................5555wynnyyyo5",
  ".5oyynnwyywww55555555555555555wwwyywnnyyo5.",
  "..55oonnyyyyywwwwwwwwwwwwwwwwwyyyyynnoo55..",
  "....555oyyyyyyyyyyyyyyyyyyyyyyyyyyyo555....",
  ".......555oooyyyyyyyyyyyyyyyyyyoo555.......",
  "..........555ooooooooooooooooo555..........",
  ".............55555555555555555............."
};

static const char *const FLOAT[] = {
  "..555..",
  ".5wwy5.",
  "5wwyyo5",
  "5wyyyo5",
  "5wyyyo5",
  "5yyyoo5",
  "5ooook5",
  ".5bnn5.",
  "..555.."
};

static const char *const BODY[] = {
  ".....55555.....",
  "...55wwyyy55...",
  "..5wwyyyyyyo5..",
  "..5y5555555o5..",
  ".5y5waaaaab5o5.",
  ".55wwaabbbnb55.",
  "5y5wabbnbbbn5o5",
  "5y5abb555bbn5o5",
  "5y5nb5ssk5nn5o5",
  ".5yn5skokk5no5.",
  ".5y55skokk55o5.",
  "..5wy5kkk5yo5..",
  "..5wyy555yyo5..",
  "...5wyyyyyo5...",
  "...5wyyyyyo5...",
  "....5yyyyo5....",
  "....5oyyoo5....",
  ".....5ooo5.....",
  "......555......"
};

static const char *const TAIL[] = {
  "........555........",
  ".......5wyo5.......",
  ".......5wyo5.......",
  "....5555wyo5555....",
  "..55www5yyo5www55..",
  ".5wyyyy5yyo5yyyyy5.",
  "5yyyooo5yyo5oooyyo5",
  ".5555555ooo5555555.",
  "........555........"
};

static const char *const EASY_TAIL[] = {
  "........555........",
  ".......5wyo5.......",
  "..5555.5wyo5.......",
  ".5wwww55wyo5.......",
  "5yyyoyy5yyo555.....",
  ".55oooo5yyo5ww55...",
  "...55555yyo5yyyw55.",
  ".......5yoo5yyyyyo5",
  "........5555ooooo5.",
  "............55555.."
};

static const char *const BANK_TAIL[] = {
  "..555..............",
  ".5www55..555.......",
  "5wyyyy555wyo5......",
  ".5ooyyyw5wyo5......",
  "..555ooy5wyo5......",
  ".....5555yyo555....",
  "........5yo5www55..",
  "........5yo5yyyyy5.",
  ".........555oooyyo5",
  "............555555."
};

static const char *const SILK_A[] = {
  "...........555.",
  "..555....55rrd5",
  ".5rrr5555rrrrd5",
  "5drrrrrrrrdd55.",
  ".555drrdd555...",
  "....55555......"
};

static const char *const SILK_B[] = {
  ".555.......555.",
  "5rrr55...55rrd5",
  ".5drrr555rrrrd5",
  "..55drrrrrdd55.",
  "....55ddd555...",
  "......555......"
};

static const char *const SILK_C[] = {
  "...........555.",
  ".........55rrd5",
  "...555555rrrrd5",
  ".55rrrrrrrdd55.",
  "5drrdddd5555...",
  ".5555555......."
};

static const char *const SILK_UP[] = {
  ".5555.........",
  "5drrr55.......",
  ".555rrd5......",
  "...5rrd5......",
  "....5rrd5.....",
  ".....5rrd55...",
  "......55rrr55.",
  "........55ddd5",
  "..........555."
};

static const char *const SHADE[] = {
  "..............44..............",
  ".............4444.............",
  "..44444444444444444444444444..",
  "444444444444444444444444444444",
  "..44444444444444444444444444..",
  "......44.....4444.....44......",
  "..........4444444444..........",
  "............444444............"
};

static void shadow(void) {
  Point p = plane();
  int x = pk_round(p.x + 7);
  int y = sea(x) + 55 + pk_round(g.craft.y * .2f);
  pk_art_zoom(PK_ART(SHADE), x, y, 1 + g.craft.y * .0022f, 0);
}

static void propeller(int x, int y) {
  static const int blade[][2] = {
    {13,0},{11,5},{6,8},{0,9},{-6,8},{-11,5},
    {-13,0},{-11,-5},{-6,-8},{0,-9},{6,-8},{11,-5}
  };
  for (int k = 0; k < 3; k++) {
    const int *b = blade[((int)g.prop + k * 4) % 12];
    int dx = b[0], dy = b[1];
    int u = pk_round(-dy / 9.0f), v = pk_round(dx / 13.0f);
    pk_line(x, y, x + dx, y + dy, LCD5);
    pk_line(x + dx / 3 + u, y + dy / 3 + v, x + dx + u, y + dy + v, LCD4);
    pk_line(x + dx * 3 / 4, y + dy * 3 / 4, x + dx, y + dy, CREAM);
    pk_line(x + dx - u, y + dy - v, x + dx - 3 * u, y + dy - 3 * v, LCD0);
  }
}

static void seaplane(void) {
  Point p = plane();
  int x = pk_round(p.x), y = pk_round(p.y);
  int flip = g.tilt.x < 0;
  int bank = pk_absf(g.tilt.x) > .53f ? 2 : pk_absf(g.tilt.x) > .13f;
  int crumple = g.hit > 6;
  if (crumple) bank = 0;
  int roll = flip ? -bank : bank;
  int tuck = crumple ? 2 : g.shine > 14 ? 1 : 0;
  int up = crumple ? 2 : pk_round(g.tilt.y * 2) + tuck;
  if (g.boost || g.power > .73f) {
    for (int k = -1; k <= 1; k += 2)
      for (int i = 1; i < (g.boost ? TRAIL : 6); i++) {
        int dx = k * (17 + i / 3), dy = k * roll * 3 + 2 * i;
        pk_line(pk_round(g.trail[i-1].x + dx), pk_round(g.trail[i-1].y + dy - 2),
                pk_round(g.trail[i].x + dx), pk_round(g.trail[i].y + dy),
                i < 5 && g.boost ? CREAM : i < 8 ? LCD0 : LCD1);
      }
  }
  for (int k = -1; k <= 1; k += 2) {
    int fx = x + (bank == 2 ? 13 : 15) * k - roll;
    int fy = y + 4 + k * roll * 3 - tuck;
    for (int d = -1; d <= 1; d += 2) {
      pk_line(fx + 3 * d + roll, fy - 6, fx + d, fy + 2, LCD5);
      pk_line(fx + 3 * d + roll + 1, fy - 6, fx + d + 1, fy + 2, LCD4);
    }
    pk_art(PK_ART(FLOAT), fx - 3, fy, 0);
  }
  PkArt wing = bank == 2 ? PK_ART(DIVE) : bank ? PK_ART(LEAN) : PK_ART(WING);
  PkArt tail = bank == 2 ? PK_ART(BANK_TAIL) : bank ? PK_ART(EASY_TAIL) : PK_ART(TAIL);
  propeller(x + roll * 2, y - 8 + up);
  pk_art_mid(crumple ? PK_ART(BUCKLED) : wing, x, y - 1 + tuck, flip);
  pk_art(PK_ART(BODY), x - 7 + roll, y - 10 + up, 0);
  pk_art(tail, x - 9 - roll, y + 4 - bank - up, flip);
  int wave = g.ticks / 5 % 4;
  PkArt scarf = wave == 0 ? PK_ART(SILK_B) : wave == 2 ? PK_ART(SILK_C) : PK_ART(SILK_A);
  if (!crumple) pk_art(scarf, x - 14 + roll, y + 1 + up, 0);
  else {
    pk_art(PK_ART(SILK_UP), x - 13, y - 3, 0);
    sparkle(x - 12, y - 8, 3, GOLD);
    sparkle(x + 10, y - 10, 2, CREAM);
  }
  if (g.safe && (g.safe / 10) % 2) {
    sparkle(x - 22, y - 7, 2, CREAM);
    sparkle(x + 21, y + 6, 1, CREAM);
  }
}

static const char *const ENVELOPE[] = {
  ".......55555555.......",
  ".....55rrrwwwrr55.....",
  "...55wrrrwwwwwrrd55...",
  "..5wwrrrrwwwwwrrrdw5..",
  "..5wrrrrrwwwwwrrrr05..",
  ".5wwrrrrrwwwwwrrrr015.",
  ".5wrrrrrwwwwwwwrrrr15.",
  "5wwrrwrrwwwwwwwrrrr015",
  "5wrrwwrrwwwwwwwrrrr015",
  "5wrrwrrrwwwwwwwrrrr015",
  "5wrrrrrrwwwwwwwrrrr015",
  "5wrrrrrrwwwwwwwrrrr015",
  "5wrrrrrrwwwwwwwrrrd015",
  ".50rrrrrwwwwwwwrrrd15.",
  ".50rrrrrr00000rrrrd15.",
  "..51drrrr00000rrrd15..",
  "..551drrr00000rrdd55..",
  "...551drr00000rdd55...",
  "....55dddr111rdd55....",
  "......5dddddddd5......",
  ".......55555555.......",
  ".......5..yy..5.......",
  "........5.oo.5........",
  ".......55555555.......",
  ".......5ykkkkk5.......",
  ".......5okokok5.......",
  "........555555........"
};

static const char *const GULL_UP[] = {
  ".55.....................55.",
  "5nn5...................5nn5",
  "5nnn5.................5nnn5",
  ".5n005...............500n5.",
  ".5www05....55555....50www5.",
  "..5www05..5wwwww5..50www5..",
  "...5www055wwwwwww550www5...",
  "....5www05w5www5w50www5....",
  ".....5wwww55www55wwww5.....",
  "......551wwrrrrrww155......",
  "........5105rrr5015........",
  ".........510555015.........",
  "..........5500055..........",
  "............555............"
};

static const char *const GULL_DOWN[] = {
  "...........55555..........",
  "..........5wwwww5.........",
  ".........5wwwwwww5........",
  ".......555w5www5w555......",
  ".....55www55www55www55....",
  "....5wwwwwwrrrrrwwwwww5...",
  "...5ww055105rrr501550ww5..",
  "..5w005..510555015..500w5.",
  "..5n05....5500055....50n5.",
  ".5nn5.......555.......5nn5",
  ".5n5...................5n5",
  "..5.....................5."
};

static const char *const CRAG[] = {
  "........44444.......",
  "......44gggg44......",
  ".....4gg33ggg34.....",
  "....4gg43333334.....",
  "....433211243344....",
  "...4322112442334....",
  "...4210123433234....",
  "...4211233433334....",
  "..43211234343334....",
  "..421123343443344...",
  "..421123433443234...",
  "..421223433443234...",
  "..431223433443234...",
  "..431223443443334...",
  "..4312334434433344..",
  "..4322334434433234..",
  "..4332334434443234..",
  "..4332344433443334..",
  "..4332344433444334..",
  "..4332144433444334..",
  ".44322124423444334..",
  ".43221124423444334..",
  ".42211234423444334..",
  ".42112334433444334..",
  ".42212334433444334..",
  ".432223344334443344.",
  ".432223344344443234.",
  ".433233444344443234.",
  ".433233444334443334.",
  ".433234444334443334.",
  ".432334444334443334.",
  ".432334444334443334.",
  ".432334444334443344.",
  ".433344444334443344.",
  "44333444443334433444",
  "43334444444334443334",
  "43344444444444444334",
  "43344444444444444444",
  "43444444444444444444",
  "44444444444444444444"
};

static const char *const BRIDGE[] = {
  "......................44444444.....",
  "..............44444444gggggggg44444",
  "..........4444gggggggg33333gggggggg",
  "........44gggg333gg333222233333ggg3",
  "......44gg3333233333311112223333333",
  ".....4g3321122222111112222233322222",
  "....4g33111211111112223333243333333",
  "...4g332111112222333334444444444444",
  "..4g3322112223333444444444444444444",
  "..43322112334444444444444444.......",
  ".4322112334444444444...............",
  ".4321233344444444..................",
  "43222334444444.....................",
  "43333344444........................",
  "434444444..........................",
  "4444444............................"
};

static void cliffs(int kind, int x, int y, float s, int r) {
  float h = r + s * 22;
  int top = y - r;
  for (int k = -1; k <= 1; k += 2) {
    int u = x + pk_round(k * h);
    if (u > -32 && u < PK_W + 32 && top < PK_H) {
      // The top belongs to the ring, the base to the sea. Stretch only the rock face.
      int foot = sea(u) + pk_round((58 + g.craft.y * .16f) * s);
      if (foot < y + r + 4) foot = y + r + 4;
      int n = pk_round(pk_clamp((foot - top) / (2 * s), 22, 192));
      const char *rows[192];
      for (int j = 0; j < n; j++) rows[j] = CRAG[j * PK_ART(CRAG).h / n];
      foot = top + pk_round(n * 2 * s);
      int w = pk_round(23 * s);
      pk_box(u - w, foot - 1, 2 * w, 2, LCD0);
      pk_box(u - w * 2 / 3, foot + 1, w * 4 / 3, 1, LCD3);
      if (s > .5f) {
        pk_box(u - w - 2, foot + 2, w / 2, 1, LCD0);
        pk_box(u - w / 3, foot + 3, w, 1, LCD1);
      }
      pk_art_zoom((PkArt){rows, n}, u, foot, 2 * s, k > 0);
    }
    if (kind == ARCH && top > -12) {
      int neck = pk_round(5 * s);
      pk_box(u - neck, top - neck, 2 * neck, 3 * neck, LCD4);
      pk_art_zoom(PK_ART(BRIDGE), x + k * h * .52f, top + 7 * s, h * 1.06f / 35, k > 0);
    }
  }
}

static void traffic(int kind, Point p, float s) {
  int bird = kind == GULL, flap = (g.ticks / 10) & 1;
  PkArt art = bird ? (flap ? PK_ART(GULL_UP) : PK_ART(GULL_DOWN)) : PK_ART(ENVELOPE);
  float zoom = (bird ? 1.32f : 1.47f) * s;
  pk_art_zoom(art, p.x, p.y + zoom * (.5f * art.h + (bird ? (flap ? 2 : -2) : 0)), zoom, 0);
}

static void warning(void) {
  int kind = g.line[0].visitor;
  if (!kind) return;
  float s = scale(g.gap - .45f);
  Point h = project(visitor(0), s), a = plane();
  int x = pk_round(h.x), y = pk_round(h.y - (kind == GULL ? 12 : 19) * s) - 10;
  if (pk_absf(h.x - a.x) < 21 && pk_absf(h.y - a.y) < 27)
    y = pk_minf(y, a.y - 24);
  if (y < PK_HUD + 1) y = PK_HUD + 1;
  pk_box(x - 3, y, 7, 9, LCD5);
  pk_sign(x - 2, y + 1, '!', (g.ticks / 14) % 2 ? RED : CREAM);
}

static void passing(void) {
  if (!g.behind) return;
  float t = g.out, away = 180 * t * t;
  Point p = g.passed;
  if (g.behind == GULL || g.behind == BALLOON) {
    p.x += g.escape.x * away;
    p.y += g.escape.y * away;
    traffic(g.behind, p, 1 + .5f * t);
  } else {
    cliffs(g.behind, pk_round(p.x), pk_round(p.y), 1 + .5f * t, size() + pk_round(away));
  }
}

// Draw the tubing in concentric cutouts. Keep both ink edges even at small sizes.
static void tube(int x, int y, int r, int gold, int lit) {
  int width = r < 9 ? 3 : r < 13 ? 4 : r < 19 ? 5 : r < 25 ? 6 : 7;
  int hole = r - width;
  int dark = gold ? BROWN : NAVY, mid = gold ? ORANGE : BLUE, light = gold ? GOLD : AQUA;
  for (int j = -r; j <= r; j++) {
    int outside = (int)pk_sqrt(r * (r + 1) - j * j);
    int inside = (int)pk_sqrt(hole * (hole + 1) - j * j);
    for (int i = -outside; i <= outside; i++) {
      if (i == -inside && inside) { i = inside; continue; }
      int d = i * i + j * j;
      int c = light, sunward = i + j < -r / 4;
      if (d > r * (r - 1) || d <= (hole + 1) * (hole + 2)) c = r < 9 ? LCD4 : LCD5;
      else if (r >= 9) {
        if (d > (r - 1) * (r - 2)) c = sunward ? CREAM : mid;
        else if (width > 4 && d <= (hole + 2) * (hole + 3)) c = sunward ? mid : dark;
        else if (width > 5 && i + j > r && !lit) c = mid;
        if (pk_absf(i - j) < r * .16f || pk_absf(i + j) < r * .16f) c = CREAM;
      }
      pk_dot(x + i, y + j, c);
    }
  }
  if (r > 11) {
    int d = pk_round((r - 2) * .72f);
    sparkle(x - d, y - d, 2 + (g.ticks / 7 % 3), CREAM);
    sparkle(x + d, y + d, 1 + (g.ticks / 6 % 2), CREAM);
  }
}

static const char *const FEATHER[] = {
  "555555555",
  ".5wwwwwa5",
  "..55aaa55",
  "...5wwa5.",
  "....5555."
};

static const char *const POINTER[] = {
  "...55.....",
  "...5w55...",
  "5555www55.",
  "5wwwwaaaw5",
  "5aaaaaaab5",
  "5555abb55.",
  "...5b55...",
  "...55....."
};

static const char *const CLIMB[] = {
  "...55...",
  "..5ww5..",
  "..5wa5..",
  ".5waab5.",
  ".5waab5.",
  "5wwaaab5",
  "55waab55",
  ".5waab5.",
  ".5waab5.",
  ".555555."
};

static const char *const DIAGONAL[] = {
  "..55555555",
  ".5wwwwwww5",
  "..55aaaab5",
  "...5aaabb5",
  "..5waabab5",
  ".5waab5ab5",
  "5waab5.5b5",
  ".5ab5..5b5",
  "..55....55"
};

static void guide(Point at) {
  Point a = plane();
  float dx = at.x - a.x, dy = at.y - a.y;
  if (dx * dx + dy * dy < square(size() - 3)) return;
  float tx = (dx < 0 ? a.x - 7 : 184 - a.x) / pk_maxf(.01f, pk_absf(dx));
  float ty = (dy < 0 ? a.y - 18 : 120 - a.y) / pk_maxf(.01f, pk_absf(dy));
  float edge = pk_minf(tx, ty);
  int x = pk_round(a.x + dx * edge), y = pk_round(a.y + dy * edge);
  int lr = dx < 0 ? PK_FLIP_X : 0, ud = dy > 0 ? PK_FLIP_Y : 0;
  if (pk_absf(dx) > 2.4f * pk_absf(dy)) pk_art_mid(PK_ART(POINTER), x, y, lr);
  else if (pk_absf(dy) > 2.4f * pk_absf(dx)) pk_art_mid(PK_ART(CLIMB), x, y, ud);
  else pk_art_mid(PK_ART(DIAGONAL), x, y, lr | ud);
}

static void rings(void) {
  int gold = g.chain >= 7;
  for (int i = 2; i >= 0; i--) {
    float s = scale(g.gap + i);
    Point p = target(i), q = project(p, s);
    int x = pk_round(q.x), y = pk_round(q.y), r = pk_round(size() * s);
    int lit = !i && distance(p, g.craft) < size() - 3;
    if (g.line[i].coast && r >= 4) cliffs(g.line[i].coast, x, y, s, r);
    if (r >= 4) tube(x, y, r, gold, lit);
    if (!i && lit) {
      pk_art(PK_ART(FEATHER), x - r - 7, y - 2, 0);
      pk_art(PK_ART(FEATHER), x + r - 1, y - 2, PK_FLIP_X);
    }
    if (g.line[i].visitor && i <= 1) {
      float z = scale(g.gap + i - .45f);
      traffic(g.line[i].visitor, project(visitor(i), z), z);
    }
  }
  passing();
  if (g.shine) {
    int elapsed = 21 - g.shine;
    for (int j = 0; j < 16; j++) {
      float a = j * .3926991f + elapsed * .022f;
      float r = g.radius + elapsed * (j & 1 ? .6f : 1.1f);
      int x = pk_round(g.caught.x + r * pk_cos(a)), y = pk_round(g.caught.y + r * pk_sin(a));
      sparkle(x, y, g.shine / (j & 1 ? 7 : 11), j % 3 ? CREAM : gold ? GOLD : AQUA);
    }
  }
}

static const char *const BROKEN[] = {
  "..aaa...",
  ".aa.aa.r",
  "aa...rr.",
  "a...rr.a",
  "a..rr..a",
  "..rr..aa",
  ".rr..aa.",
  "rr.aaa.."
};

static void points(void) {
  if (!g.pop) return;
  int value = g.value > 0 ? g.value : -g.value;
  int w = value >= 100 ? 25 : value >= 10 ? 19 : 13;
  int lost = g.value < 0;
  if (lost) w += 9;
  int x = pk_round(pk_clamp(g.label.x - w / 2, 2, 190 - w));
  int y = pk_round(pk_maxf(14, g.label.y - 23 - (40 - g.pop) * .44f));
  int color = lost ? RED : g.doubled ? GOLD : CREAM;
  pk_box(x, y - 1, w, 9, LCD5);
  pk_box(x - 1, y, w + 2, 7, LCD5);
  if (lost) {
    pk_art(PK_ART(BROKEN), x, y, 0);
    x += 9;
  }
  pk_sign(x + 1, y, lost ? '-' : '+', color);
  pk_num(x + 7, y, value, color);
}

static const char *const BOLT[] = {
  "....55.",
  "...5y5.",
  "..5y5..",
  ".5yy555",
  "5yyyyy5",
  "555yy5.",
  "..5y5..",
  ".5y5...",
  ".55...."
};

static const char *const PIP[] = {
  "..555..",
  ".5www5.",
  "5wa5aa5",
  "5a5.5b5",
  "5aa5ab5",
  ".5bbb5.",
  "..555.."
};

static const char *const GOLD_PIP[] = {
  "..555..",
  ".5wwy5.",
  "5wy5yy5",
  "5y5.5o5",
  "5yy5yo5",
  ".5ooo5.",
  "..555.."
};

static void instruments(void) {
  pk_hud(0, 0, (g.time + 59) / 60);
  if (g.pop && g.value >= 100) {
    pk_box(29, 1, 23, 9, LCD5);
    int c = g.doubled ? GOLD : AQUA;
    pk_sign(30, 2, '+', c);
    pk_num(36, 2, 1, c);
    pk_sign(40, 2, '.', c);
    pk_num(46, 2, 5, c);
  }
  pk_art(PK_ART(BOLT), 55, 1, 0);
  pk_frame(63, 2, 17, 7, LCD5);
  pk_box(64, 3, 15, 5, LCD3);
  pk.charge = (float)(RECHARGE - g.reload) / RECHARGE;
  pk_box(64, 3, 15 * (RECHARGE - g.reload) / RECHARGE, 5, g.reload ? LCD0 : GOLD);
  for (int i = 0; i < 7; i++) {
    int x = 85 + 8 * i;
    if (i < g.chain) pk_art(g.chain >= 7 ? PK_ART(GOLD_PIP) : PK_ART(PIP), x, 2, 0);
    else pk_ring(x + 3, 5, 2, LCD3);
  }
  if (g.chain >= 7) {
    pk_sign(142, 2, 'x', LCD5);
    pk_num(148, 2, 2, LCD5);
  }
}

static void draw(void) {
  world();
  shadow();
  rings();
  pk_bits_draw(0, 0);
  seaplane();
  points();
  guide(project(target(0), 1));
  warning();
  instruments();
}

static void bot(PkPad *p) {
  // Look up every fifth of a second. Aim at the visible opening and bank away from traffic.
  Point a = plane(), goal = project(target(0), scale(g.gap));
  if (g.ticks % 12 == 0) {
    float x = goal.x - a.x + 4 * pk_sin(g.ticks * .045f);
    float y = goal.y - a.y + 4 * pk_cos(g.ticks * .034f);
    if (g.line[0].visitor && g.gap < .88f) {
      Point h = project(visitor(0), scale(g.gap - .45f));
      if (distance(a, h) < 31) x += h.x > a.x ? -22 : 22;
    }
    g.stick.x = pk_clamp(x * .013f, -.52f, .52f);
    g.stick.y = pk_clamp(y * .016f, -.50f, .50f);
  }
  p->roll = g.stick.x;
  p->pitch = -g.stick.y;
  p->throttle = .47f + .18f * pk_sin(g.ticks * .009f);
  if (!g.reload && g.gap > .17f && g.gap < .32f && distance(a, goal) < 16) p->keys = PK_Y;
}

const PkGame pk_sky_rings = {
  "sky-rings", "SKY RINGS", "Tilt to fly through the rings. Lever: speed.", PK_FLIGHT,
  .right = { PK_Y, "BOOST", "boost", 1 }, .start = start, .step = step, .draw = draw, .bot = bot
};
