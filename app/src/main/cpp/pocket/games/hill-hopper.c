// HILL HOPPER. A metre is eight pixels. Positive angles put the nose down.
#include "../pocket.h"

enum { METRE = 8, HILL_METRES = 30, HILL = HILL_METRES * METRE, REGION = 10 * HILL, SHAPES = 80 };
enum { MEADOW, FOREST, SNOW, MOON };
static const float pi = 3.14159265f, axle = 13, reach = 8, radius = 7;

typedef struct { int crest, foot, rise, dip, end, drop; } Hill;
typedef struct { float x, y, load, speed; } Wheel;
typedef struct { float x, y; int value, life, color; } Prize;
static struct Run {
  Hill hills[SHAPES];
  int taken[SHAPES];
  float x, y, vx, vy, angle, spin, roll, tilt, gas, brake, fuel;
  Wheel wheel[2];
  float camera, launch, turn, peak, bounce;
  int metres, air, chain, chainTime, hit, stop, over, boost;
  int gasTime, brakeTime, prize, recordScore, recordMetres;
  Prize prizes[4];
} g;

static int place(int x) { return x < 0 ? MEADOW : x / REGION % 4; }
static Hill hill(int n) {
  // After two circuits, keep the harder set of hills.
  return g.hills[n < SHAPES ? n : SHAPES / 2 + n % (SHAPES / 2)];
}
static float angleOf(float a) {
  return a - 2 * pi * pk_floor((a + pi) / (2 * pi));
}

// The rounded pieces of a hill meet with horizontal tangents, even
// across a change of country. The same profile locates the coins and tyres.
static float curve(float t) { return t * t * (3 - 2 * t); }
static float ramp(float t) { return curve(t - .58f * t * (1 - t)); }

static float road(float x) {
  if (x <= 0) return 0;
  int n = (int)x / HILL;
  Hill h = hill(n);
  float u = x - n * HILL;
  if (u < h.foot) return h.dip * curve(u / h.foot);
  // Break up the single jumps with a table top or a pair of smaller humps.
  if (n > 1 && n % 4 == 1 && u < h.end) {
    float a = h.crest - 25, b = h.crest + 25;
    if (u < a) return pk_mix(h.dip, -h.rise, curve((u - h.foot) / (a - h.foot)));
    if (u < b) {
      float dip = n % 8 == 5 ? .54f * h.rise : 0;
      return -h.rise + dip * curve(1 - pk_absf(u - h.crest) / 25);
    }
    return pk_mix(-h.rise, h.drop, curve((u - b) / (h.end - b)));
  }
  if (u < h.crest) return pk_mix(h.dip, -h.rise, ramp((u - h.foot) / (h.crest - h.foot)));
  if (u < h.end) return pk_mix(h.drop, -h.rise, ramp((h.end - u) / (h.end - h.crest)));
  return h.drop * (1 - curve((u - h.end) / (HILL - h.end)));
}

static float slope(float x) { return (road(x + 3) - road(x - 3)) / 6; }

static void start(void) {
  // Pocket saves points. Keep the odometer reading with this session's
  // record so a flip doesn't move the finish flag another fifty metres.
  int last = g.recordScore == pk.best ? g.recordMetres : pk.best;
  g = (struct Run){.recordScore = pk.best, .recordMetres = last};
  for (int i = 0; i < SHAPES; ++i) {
    int k = (int)pk_minf(i / 2, 17), height = 19 + k * 2 + pk_range(-3, 5);
    int dip = pk_range(0, 5) + k / 3;
    int crest = pk_range(111, 143);
    int end = pk_range(196, 214);
    // A long run-up and a short drop make a jump. A broad back gives
    // the driver time to get the wheels down before the next climb.
    if (i % 4 == 2) { crest = 139; end = 198; }
    if (i % 4 == 1) { crest = 123; end = 210; height = height * 2 / 3; dip += 3; }
    if (place(i * HILL) == MOON) {
      height = height * 4 / 5;
      if (i % 2) dip += 5;
    }
    g.hills[i] = (Hill){crest, pk_range(31, 48), height, dip, end,
                        i % 3 == 1 ? 7 + k / 3 : pk_range(0, 4)};
  }
  g.hills[0] = (Hill){95, 24, 16, 0, 189, 4};
  g.hills[1] = (Hill){116, 42, 22, 6, 206, 6};
  g.hills[2] = (Hill){129, 38, 27, 5, 192, 4};
  g.y = -14;
  g.wheel[0] = (Wheel){-axle, -radius, 0, 0};
  g.wheel[1] = (Wheel){axle, -radius, 0, 0};
  g.camera = pk.demo ? -82 : -97;
  g.fuel = 100;
}

static void prize(float x, float y, int points, int c) {
  pk_add(points);
  g.prizes[g.prize++ % 4] = (Prize){x - g.x + 49, y - g.camera - 13, points, 40, c};
}

typedef struct { float x, y; int can, bit; } Pickup;

static int supply(int n) { return n % 4 == 3; }
static int firstItem(int n) { return n % 2 && n != 1 ? 5 : 0; }

static Pickup pickup(int n, int i) {
  Hill h = hill(n);
  if (i == 5) {
    int moon = place(n * HILL) == MOON;
    float x = n * HILL + (moon ? h.crest - 3 : h.end);
    return (Pickup){x, road(x) - (moon ? 22 : 17), 1, 32};
  }
  // Trail the crest. At speed the truck meets the last coin on the way down.
  float t = i * .25f, arc = 4 * t * (1 - t);
  float start = n * HILL + h.crest - 32;
  float span = n ? 88 : 68;
  float x = start + span * t;
  float y = pk_mix(road(start), road(start + span), t) - 17 - (16 + h.rise * .76f) * arc;
  // On the bigger jumps the truck is still high over the valley floor.
  float lift = (h.rise - 15) * 1.35f + h.dip * .45f;
  if (place(n * HILL) == MOON) lift += 24;
  return (Pickup){x, y - t * t * t * lift, 0, 1 << i};
}

static void collect(void) {
  int here = (int)g.x / HILL;
  for (int n = here > 0 ? here - 1 : 0; n <= here; ++n) {
    int *mask = &g.taken[n % SHAPES];
    for (int i = firstItem(n); i < 5 + supply(n); ++i) {
      Pickup a = pickup(n, i);
      if (*mask & a.bit) continue;
      float dx = pk_absf(g.x - a.x), dy = pk_absf(g.y - 3 - a.y);
      if (dx > (a.can ? 29 : 26) || dy > (a.can ? 31 : 26) || dx + dy > (a.can ? 49 : 42)) continue;
      *mask |= a.bit;
      if (a.can) {
        g.fuel = pk_minf(100, g.fuel + 39);
        pk_sound(S_POWER); pk_buzz(PK_MEDIUM);
        pk_burst(a.x, a.y, 14, 1.2f, AQUA, CREAM);
        prize(a.x, g.y - 24, 5, AQUA);
      } else {
        g.chain = g.chainTime ? g.chain + 1 : 1;
        g.chainTime = 24;
        int last = g.chain == 5;
        pk_burst(a.x, a.y, last ? 11 : 4, .85f, CREAM, GOLD);
        pk_sound(last ? S_GEM : S_COIN); pk_buzz(PK_LIGHT);
        if (last || i == 4) prize(a.x, g.y - 24, last ? 6 : 1, GOLD);
        else pk_add(1);
      }
    }
  }
}

static void finish(int crash) {
  if (!pk.demo && pk.score > pk.best) {
    g.recordScore = pk.score;
    g.recordMetres = g.metres;
  }
  g.over = 33;
  g.stop = 3;
  g.bounce = 3;
  pk_sound(crash ? S_BOOM : S_HURT);
  pk_buzz(PK_HEAVY);
  pk_burst(g.x, g.y - 4, 25, 1.6f, crash ? ORANGE : LCD3, CREAM);
}

// A spring pushes along the normal of the patch the wheel is rolling over.
// Its damper sees both the centre's velocity and the body's rotation.
static Wheel tyre(int front) {
  float s = pk_sin(g.angle), c = pk_cos(g.angle), arm = front ? axle : -axle;
  float dx = arm * c - reach * s, dy = arm * s + reach * c;
  float x = g.x + dx, y = g.y + dy;
  float m = slope(x), ny = 1 / pk_sqrt(1 + m * m), nx = m * ny;
  float depth = radius + (y - road(x)) * ny;
  float speed = (g.vy + dx * g.spin) * ny - (g.vx - dy * g.spin) * nx;
  float load = depth > 0 ? pk_clamp(.042f * depth + .17f * speed, 0, .9f) : 0;
  float squash = pk_clamp(depth, 0, 6);
  return (Wheel){x + squash * nx, y - squash * ny, load, speed};
}

static void drive(float gravity, float dt) {
  float fx = 0, fy = gravity, torque = 0;
  int wheels = 0;
  for (int i = 0; i < 2; ++i) {
    Wheel w = tyre(i);
    if (!w.load) continue;
    ++wheels;
    float m = slope(w.x), f = w.load / pk_sqrt(1 + m * m);
    fx += f * m;
    fy -= f;
    torque -= f * ((w.x - g.x) + (w.y - g.y) * m);
  }

  if (wheels || g.air < 5) {
    float motor = g.gas * .086f - .037f * g.vx;
    if (g.brake > 0) motor = -g.brake * (g.vx > 0 ? .14f : .057f) - .044f * g.vx;
    if (!g.gas && !g.brake) motor = -.018f * g.vx;
    if (!wheels) motor *= .35f;
    float m = slope(g.x);
    fx += motor;
    fy += motor * m;
    torque -= pk_clamp(motor * 3, -.22f, .22f);
  }
  float lean = g.tilt;
  if (wheels) {
    torque += lean * .64f - 7 * g.spin;
    // The loaded tyre and the drooping spring resist tipping over
    // while crawling. At speed the driver can still pull a wheelie.
    if (wheels == 1) {
      float diff = angleOf(pk_atan2(slope(g.x), 1) - g.angle);
      float assist = pk_clamp(1.7f - pk_absf(g.vx) * .7f, .25f, 1);
      torque += assist * (diff * 1.45f - 5 * g.spin);
    }
  } else {
    torque += lean * 2.65f - 4 * g.spin;
    float help = pk_clamp(1 - 1.8f * pk_absf(lean), 0, 1);
    float aim = pk_atan2(slope(g.x + g.vx * 8), 1);
    torque += help * (1.12f * angleOf(aim - g.angle) - 20 * g.spin);
  }
  g.vx = pk_clamp(g.vx + fx * dt, -1.35f, 2.85f);
  g.vy = pk_clamp(g.vy + fy * dt, -3.1f, 4.3f);
  g.spin = pk_clamp(g.spin + torque * (dt / 183), -.18f, .18f);
  g.x = pk_maxf(-32, g.x + g.vx * dt);
  if (g.x == -32) g.vx = pk_maxf(0, g.vx);
  g.y += g.vy * dt;
  g.angle = angleOf(g.angle + g.spin * dt);
  g.roll += (wheels ? g.vx : g.gas * 2.2f - g.brake) * dt;
}

static int closeToDirt(Wheel w) {
  float m = slope(w.x);
  return road(w.x) - w.y < radius * pk_sqrt(1 + m * m) + 2;
}

static void land(void) {
  int both = closeToDirt(g.wheel[0]) && closeToDirt(g.wheel[1]);
  float length = g.x - g.launch;
  int flips = (int)((pk_absf(g.turn) + 1.3f) / (2 * pi));
  int score = flips * 50;
  if (length > 48) score += (int)(length / METRE);
  if (g.peak > 1.55f && !flips) score += 8;
  if (both && length > 24) {
    g.boost = 17;
    g.vx = pk_minf(2.85f, g.vx + .46f);
    g.fuel = pk_minf(100, g.fuel + 2);
    score += 3;
  }
  if (flips) g.fuel = pk_minf(100, g.fuel + flips * 5);
  g.bounce = 2.5f;
  pk_burst(g.x - 10, g.y + 11, 7, .8f, LCD1, LCD0);
  if (score) prize(g.x, g.y - 20, score, flips ? GOLD : CREAM);
  float impact = pk_maxf(g.wheel[0].speed, g.wheel[1].speed);
  if (!both && !g.hit && impact > 2.45f) {
    g.hit = 120;
    g.stop = 3;
    g.vx *= .82f;
    pk_burst(g.x, g.y + 12, 9, 1.1f, ORANGE, LCD0);
    pk_sound(S_HIT); pk_buzz(PK_HEAVY);
  } else {
    pk_sound(flips ? S_WIN : g.boost ? S_POWER : S_BOUNCE);
    pk_buzz(score ? PK_MEDIUM : PK_LIGHT);
  }
}

static void ride(void) {
  float old = g.angle;
  float gravity = place((int)g.x) == MOON ? .039f : .062f;
  for (int i = 0; i < 3; ++i) drive(gravity, 1.0f / 3);
  g.wheel[0] = tyre(0);
  g.wheel[1] = tyre(1);
  g.turn += angleOf(g.angle - old);
  g.peak = pk_maxf(g.peak, pk_absf(g.angle));

  for (int i = -2; i <= 10; i += 6) {
    float x = g.x + i * pk_cos(g.angle) + 13 * pk_sin(g.angle);
    float y = g.y + i * pk_sin(g.angle) - 13 * pk_cos(g.angle);
    if (y >= road(x)) { finish(1); return; }
  }
  if (g.wheel[0].load || g.wheel[1].load) {
    if (g.air >= 9) land();
    g.air = 0;
    g.launch = g.x;
    g.peak = g.turn = 0;
  } else {
    if (++g.air == 9) pk_sound(S_JUMP);
  }
  if (!g.air && g.vx > .6f && pk.frame % 4 == 0)
    pk_puff(g.wheel[0].x - 5, g.wheel[0].y + 4, 2, LCD0);
  if (g.gas && pk.frame % 9 == 0) pk_puff(g.x - 21 * pk_cos(g.angle), g.y - 21 * pk_sin(g.angle), 2, LCD2);
}

static float pedal(float v, int *time, float old) {
  if (v > .08f) {
    if (!old) *time = 6;
    else if (*time) --*time;
    return v;
  }
  if (*time) --*time;
  return *time ? old : 0;
}

static void step(const PkPad *p) {
  g.gas = pedal(p->gas, &g.gasTime, g.gas);
  g.brake = pedal(p->brake, &g.brakeTime, g.brake);
  float steer = pk_clamp((pk_absf(p->steer) - .07f) / .58f, 0, 1);
  steer *= .32f + .68f * steer;
  g.tilt += ((p->steer < 0 ? -steer : steer) - g.tilt) * .27f;
  if (g.stop) { --g.stop; return; }
  pk_bits_step();
  for (int i = 0; i < 4; ++i) if (g.prizes[i].life) {
    g.prizes[i].x -= .54f;
    g.prizes[i].y -= .39f;
    --g.prizes[i].life;
  }
  if (g.over) {
    if (g.over == 1) pk_over();
    else --g.over;
    return;
  }
  g.bounce *= .76f;
  if (g.chainTime) --g.chainTime;
  if (g.hit) --g.hit;
  if (g.boost) --g.boost;
  ride();
  if (g.over) return;
  int metres = (int)g.x / METRE;
  if (metres > g.metres) {
    pk_add(metres - g.metres);
    g.metres = metres;
    if (metres % HILL_METRES == 0) g.taken[(metres / HILL_METRES + 1) % SHAPES] = 0;
  }
  collect();
  g.fuel -= .056f + (.021f + pk_minf(.03f, g.metres * .000016f)) * g.gas;
  if (g.fuel < 18 && pk.frame % 55 == 0) { pk_sound(S_TICK); pk_buzz(PK_LIGHT); }
  if (g.fuel <= 0) { g.fuel = 0; finish(0); }
  // Look over the brow early and leave more space below the truck in flight.
  float ground = .56f * road(g.x) + .44f * road(g.x + 56);
  float target = pk_minf(ground - (pk.demo ? 81 : 95), g.y - 45);
  g.camera = pk_mix(g.camera, target, .105f);
  g.camera = pk_clamp(g.camera, g.y - (pk.demo ? 72 : 99), g.y - 44);
}

static void bot(PkPad *p) {
  float m = slope(g.x + g.vx * (g.air ? 10 : 5));
  float target = pk_atan2(m, 1);
  p->gas = m < -.18f ? 1 : g.vx > 2.07f ? .75f : .94f;
  // Tuck on a tall takeoff with a big drop in sight, then unwind.
  float kick = place((int)g.x) == MOON ? -.6f : -1.16f;
  int high = g.air < 17 && g.vy < kick && road(g.x + 72) - g.y > 52;
  if (g.air && (high || (g.turn < -.5f && g.turn > -4.4f))) {
    p->steer = -.66f;
    return;
  }
  if (g.air > 3) p->steer = pk_clamp((target - g.angle) * .68f - g.spin * 6, -.5f, .5f);
  else p->steer = pk_clamp(m * .22f, -.22f, .22f);
}

// The bed lip is in front of the pup. The paws ride over it.
static const char *const truck[] = {
  "..................55555555555..............",
  ".................5wwwwwwwwwww5.............",
  "................5wyaaaaaaaaabb5............",
  "................5a5555555555bb5............",
  "................5a5waaaaaab55bb5...........",
  "................5a5waaaawabb55bb5..........",
  "................5a5aaawabbnbb55bb5.........",
  "................5a5aawabbnnnn55bb55555555..",
  "55555555555555555b555555555555bbawwwwwwww5.",
  "5wwaaaaaaaaaaaaaabbbbaaaabbbbbbbbaaaaaaabb5",
  "5bbbbbbbbbbbbbbbnba555bbbybbbbbbbbb5555byn5",
  "5wwwyyyyyyyyyyyynbbbbwyyyyybbbbbyy5www55yw5",
  "5oooy5555555oooonbbbbbyyyybbbb55555555n5oo5",
  "5nb55aabaaab55bbnbbbbbybbybbn5aaaaaaab55555",
  "555abnnnnnnnba5bnbbbbbbbbbbn5bnnnnnnnnb5wa5",
  "5wbn555555555nb5nnnnnnnnnnn5n555555555nb115",
  "5555.........5555555555555555.........55555",
  ".............5w0001111111125...............",
  "..............5555555555555................"
};
static const char *const pup[] = {
  "....5555555.....",
  "...5wwwwyyy5....",
  "..5wyooooooo5...",
  ".5wyooooowwo5...",
  ".5yooooowwwww5..",
  ".5oooooww55ww555",
  ".5oooooww55ww555",
  ".5ooookwwwwww55.",
  ".5oookww5www55..",
  "..5kkwwww5555...",
  "..5kkwwwww55....",
  ".55rrrrrrrr5....",
  ".5k5ddddd55.....",
  "5yoookwww5......",
  "5oookwwww5......",
  "5kkkwwwww5......",
  "5kkkkkkkk5......"
};
static const char *const earDown[] = {
  "....5555", "...5ook5", "..5ookk5", ".5ookkk5", ".5okkkk5", ".5kkkk5.", "..5555.."
};
static const char *const earBack[] = {
  ".5555555", "5yoookk5", "5ookkkk5", ".5kkkk5.", "..5555.."
};
static const char *const earUp[] = {
  ".5555...", ".5yoo55.", "..5ookk5", "..5okkk5", "...5kkk5", "....555."
};
static const char *const scarf[] = {"55..5555", "5r55rrr5", ".5rrdd55", "..5555.."};
static const char *const paw[] = {".555.", "5www5", "5wsw5", ".555."};
static const char *const tongue[] = {"5pp5", "5ps5", "5pp5", ".55."};
static const char *const wince[] = {"wwwww", "ww55w", "w5ww5"};
static const char *const dazed[] = {"w5w5w", "ww5ww", "w5w5w"};
static const char *const sweat[] = {"..5..", ".5a5.", "5awa5", "5aba5", ".555."};
static const char *const tyreArt[] = {
  ".....55555.....", "...554334455...", "..54445554445..", ".5445555555455.",
  ".5455500055545.", "54550wwww105545", "5355ww555w15545", "53550w5y5015555",
  "54550w555025545", "555520000225545", ".5455222225555.", ".5545555555455.",
  "..55445554455..", "...555444555...", ".....55555....."
};
static const char *const coin[] = {
  "..55555..", ".5wwyyy5.", "5wyoooyo5", "5wyowoyo5", "5yyowoyo5",
  "5yyowoyo5", "5oyyyyoo5", ".5ooooo5.", "..55555.."
};
static const char *const coinTurn[] = {
  "..555..", ".5wyy5.", "5wyoyo5", "5wyoyo5", "5yyoyo5", "5yyoyo5", "5oyyoo5", ".5ooo5.", "..555.."
};
static const char *const edge[] = {".55.", "5wy5", "5wy5", "5yy5", "5yo5", "5yo5", "5yo5", "5oo5", ".55."};
static const char *const can[] = {
  ".....5555555.", "..55.5aaaaa5.", ".5ww55a555a5.", "5aan5aaaaaa55", ".5awwwwwwwwa5",
  "5awaggggggga5", "5waggg5w5ggg5", "5wagg5ww5ggg5", "5agg5www555g5", "5agg55www5gg5",
  "5aggg5ww5ggn5", "5aggg5w5gggn5", "5agggg5gggnn5", "5bnnnnnnnnnb5", ".55555555555."
};
static const char *const pump[] = {
  ".5555....", "5waaa5.5.", "5aaab5.55", "555555..5", "5gggg5555", "5gggg55.5", "5gggg5.55", "555555..."
};
static const char *const smallFlag[] = {"555555555", "5ww55ww55", "555ww55w5", "555ww55w5", "5ww55ww55", "555555555", "5........", "5........"};

static void glint(int x, int y) {
  pk_box(x - 2, y, 5, 1, CREAM);
  pk_box(x, y - 2, 1, 5, CREAM);
}

static void part(PkArt art, int x, int y, int dx, int dy, int flags) {
  float s = pk_sin(g.angle), c = pk_cos(g.angle);
  if (pk_absf(g.angle) < .035f) pk_art_mid(art, x + dx, y + dy, flags);
  else pk_art_turn(art, x + .5f + dx * c - dy * s, y + .5f + dy * c + dx * s, g.angle, 1, flags);
}

static void body(int x, int y, int outline) {
  int moving = pk_absf(g.vx) > .3f, flap = (pk.frame / 5) % 4;
  int lift = -2 - (g.air > 3) + (int)g.bounce;
  int bob = lift + (g.bounce > 1) + (moving ? (flap == 1) : pk.frame / 30 % 2);
  int flags = outline ? PK_FLASH(LCD0) : 0;
  part(PK_ART(scarf), x, y, -21, -8 + flap % 2 + bob, flags);
  part(PK_ART(pup), x, y, -12, -12 + bob, flags);
  if (!moving) part(PK_ART(earDown), x, y, -18, -14 + bob, flags);
  else if (flap == 2) part(PK_ART(earUp), x, y, -19, -18 + bob, flags);
  else part(PK_ART(earBack), x, y, -19, -16 + bob + (flap == 0), flags);
  if (!outline) {
    if (g.over || g.hit > 108) part(PK_ART(dazed), x, y, -10, -14 + bob, 0);
    else if (g.boost > 9 || pk.frame % 157 > 149) part(PK_ART(wince), x, y, -10, -14 + bob, 0);
    if (!g.over) part(PK_ART(tongue), x, y, -8 - (moving && flap == 2), -10 + bob + (flap == 1), 0);
  }
  part(PK_ART(truck), x, y, 0, -4 + lift, flags);
  if (!outline) {
    part(PK_ART(paw), x, y, -13, -4 + lift, 0);
    part(PK_ART(paw), x, y, -7, -4 + lift, 0);
  }
}

static void pickupTruck(int left, int top, int dark) {
  int x = pk_round(g.x) - left, y = pk_round(g.y) - top;
  if (dark) {
    body(x - 1, y, 1); body(x + 1, y, 1);
    body(x, y - 1, 1); body(x, y + 1, 1);
  }
  float s = pk_sin(g.angle), c = pk_cos(g.angle);
  if (g.boost) {
    int tail = x + pk_round(-20 * c), pipe = y + pk_round(-20 * s);
    for (int i = 0; i < 3; ++i) {
      int len = g.boost + (i == 1 ? 8 : 1);
      int a = tail - pk_round(3 * (i - 1) * s), b = pipe + pk_round(3 * (i - 1) * c);
      pk_line(a, b, a - pk_round(len * c), b - pk_round(len * s), i == 1 ? GOLD : CREAM);
    }
  }
  for (int i = 0; i < 2; ++i) {
    int a = pk_round(g.wheel[i].x) - left, b = pk_round(g.wheel[i].y) - top;
    int u = x + pk_round((i ? axle : -axle) * c + 4 * s);
    int v = y + pk_round((i ? axle : -axle) * s - 4 * c);
    for (int k = -2; k <= 2; ++k) {
      int dx = pk_round(k * c), dy = pk_round(k * s);
      pk_line(u + dx, v + dy, a + dx, b + dy, k == -1 ? GOLD : k == 1 ? ORANGE : LCD5);
    }
    if (dark) pk_disc(a, b, 8, LCD0);
  }
  body(x, y, 0);
  for (int i = 0; i < 2; ++i) {
    int a = pk_round(g.wheel[i].x) - left, b = pk_round(g.wheel[i].y) - top;
    pk_art_mid(PK_ART(tyreArt), a, b, 0);
    for (int k = 0; k < 3; ++k) {
      float t = g.roll / radius + k * (2 * pi / 3);
      pk_dot(a + pk_round(2 * pk_cos(t)), b + pk_round(2 * pk_sin(t)), LCD4);
      pk_dot(a + pk_round(6 * pk_cos(t)), b + pk_round(6 * pk_sin(t)), LCD3);
    }
  }
  // One bead of sweat on the downhill side of an impending rollover.
  if (!g.over && pk_absf(g.angle) > 1.45f && g.peak < 2.85f) {
    int a = x + pk_round(-12 * c + 17 * s) + (s > 0 ? 10 : -12);
    int b = y + pk_round(-12 * s - 17 * c) - 9 + (pk.frame / 6 % 3);
    pk_art(PK_ART(sweat), a, b, 0);
  }
}

static void treats(int left, int top, int dark) {
  int first = left < 0 ? 0 : left / HILL;
  for (int n = first; n <= (left + PK_W + 8) / HILL; ++n) {
    for (int i = firstItem(n); i < 5 + supply(n); ++i) {
      Pickup p = pickup(n, i);
      if (g.taken[n % SHAPES] & p.bit) continue;
      int beat = (pk.frame / 5 + i + n) % 12;
      int x = pk_round(p.x) - left, y = pk_round(p.y) - top + (beat < 3) - (beat >= 6 && beat < 9);
      PkArt art = p.can ? PK_ART(can) : beat == 7 ? PK_ART(edge) :
                  beat == 6 || beat == 8 ? PK_ART(coinTurn) : PK_ART(coin);
      if (dark) {
        for (int j = -1; j <= 1; j += 2) {
          pk_art_mid(art, x + j, y, PK_FLASH(LCD0));
          pk_art_mid(art, x, y + j, PK_FLASH(LCD0));
        }
      }
      pk_art_mid(art, x, y, 0);
      if (!beat) glint(x - 4, y - (p.can ? 7 : 4));
    }
  }
}

static void hud(void) {
  pk_hud(0, 0, -1);
  int low = g.fuel < 20;
  pk_art(PK_ART(pump), 3, 1, low && pk.frame / 16 % 2 ? PK_FLASH(RED) : 0);
  pk_box(14, 2, 54, 7, LCD5);
  int w = pk_round(.5f * g.fuel);
  pk_box(16, 4, w, 3, low ? RED : LEAF);
  pk_box(16, 4, w, 1, low ? ORANGE : AQUA);
  for (int i = 26; i < 65; i += 10) pk_box(i, 4, 1, 3, LCD5);
  pk_art(PK_ART(smallFlag), 86, 1, 0);
  pk_num(98, 2, g.metres, LCD5);
  if (g.chainTime) {
    for (int i = 0; i < 5; ++i) {
      int x = 124 + 4 * i;
      pk_box(x, 4, 3, 3, LCD4);
      if (i < g.chain) pk_box(x, 4, 2, 2, g.chain == 5 ? CREAM : GOLD);
    }
  }
  pk_art(PK_ART(coin), 147, 1, 0);
}

// The valleys scroll in three planes, with the hedges nearest the road.
static const char *const cloud[] = {
  "..............wwwwwww..................",
  "...........wwwwwwwwwwww................",
  "..........wwww000000wwww...............",
  ".........www0000000000www..www.........",
  ".....wwwwww000000000000wwwwwwww........",
  "...wwww0000000000000000000000www.......",
  "..ww0000000000000000000000000000www....",
  "ww000000000000000000000000000000000ww..",
  "00000000000000000000000000000000000000.",
  ".......0000000000000...................",
  "..00000.................000000000000000"
};
static const char *const wisp[] = {
  ".......000000..........", ".....00wwwww00.........", "....0wwwwwwww00000.....",
  "..000000000000000000...", "0000000000000000000000.", "..............000000000"
};
static const char *const tree[] = {
  ".......33333.......", ".....331111133.....", "....31111112223....",
  "....31112222223....", "..33112222222233...", ".3111222221122223..",
  "31112222211122223..", "311222211222222223.", "3222222222222222333",
  "3222222222222222333", ".32222222322222333.", ".33222222322233333.",
  "..333222232333333..", "....33332333333....", ".......233.........",
  ".......233.........", ".......233.........", "......23333........"
};
static const char *const fir[] = {
  ".......3.......", "......123......", "......123......", ".....11223.....",
  "....1122233....", "...112222333...", ".....12333.....", "....1122233....",
  "...112222233...", "..11222223333..", ".1122222333333.", "....1233333....",
  "...112222233...", "..11222222233..", ".1122222223333.", "112222223333333",
  "..33333333333..", "......33.......", "......33.......", "......33......."
};
static const char *const spruce[] = {
  "...........3...........", "..........133..........", "..........133..........",
  ".........11333.........", ".........12333.........", "........1223333........",
  ".......122223333.......", "......12222233333......", "........1333333........",
  "........1233333........", ".......122233333.......", "......12222233333......",
  ".....1222222333333.....", "....112222223333333....", "...12222333333333333...",
  ".......123333333.......", "......11222333333......", ".....1122222333333.....",
  "....112222222333333....", "...11222222233333333...", "..1122222233333333333..",
  ".....2333333333333.....", ".....1222233333333.....", "....112222233333333....",
  "...11222222233333333...", "..1122222222333333333..", ".112222222223333333333.",
  "11222222333333333333333", "..3333333333333333333..", "..........33...........",
  "..........33...........", "..........33...........", "..........33..........."
};
static const char *const chalet[] = {
  "....33.................", "....33....33...........", "....33...3003..........",
  "....33..300003.........", "....33.30033003........", "....333003223003.......",
  "....3300323323003......", "...330032333323003.....", "..33003222222230003....",
  ".3300333333333330003...", "330033322222222330003..", "..333332332233233333...",
  "...32332yy32yy32333....", "...32332yy32yy32333....", "...3223233223322333....",
  "...3333333333333333....", "...3223222222322333....", "...3yy32333323yy333....",
  "...3yy32333323yy333....", "...3223233332322333....", "...3333333333333333...."
};
static const char *const planet[] = {
  "..................0000000..................",
  "...............000aaaaaaa000...............",
  ".............00wwwwwaaaaaaab00.............",
  "............0wwwwaaaaaaaaaaabb0............",
  "...........0wwwaaaaaaaaaaaaabbb0...........",
  "..........0wwaaaaaaaaaaaabbbbbbb0..........",
  ".........0waabbbbbbbbbbbbbbbbbbbb0.........",
  ".........0aabbbbbbbbbbbbbbbbbbbbn0.....000.",
  "........0aaaaaaaabbbbbbbbbbbbbbnnn0.000..00",
  "........0aabbbbbbbbbbbbbbbbbbbnnnn00....00.",
  ".......0abbbbbbbbbbbbbbbbbbbbbnnnn0...00...",
  ".......0abbbbbbbbbbbbbbbbbbbnnnnn00000.....",
  ".......0abbbbbbbbbbbbbbbbbnnn00000n0.......",
  "......00bbbbbbbbbbbbbbbn00000nnnnnn0.......",
  "...000.0bbbbbbbbbb000000nnnnnnnnnnn0.......",
  "..00...0bbbb000000nnnnnnnnnnnnnnnnn0.......",
  ".00....00000bbbbbbbbbbbbbbnnnnnnnnn0.......",
  "0...0000bbbbbbbbbbbbbbbbnnnnnnnnnn0........",
  "0000....0bbbbbbbbbbbbbbnnnnnnnnnnn0........",
  ".........0bbbbbbbbbbbnnnnnnnnnnnn0.........",
  ".........0bbbbbbbnnnnnnnnnnnnnnnn0.........",
  "..........0bbbbnnnnnnnnnnnnnnnnn0..........",
  "...........0bnnnnnnnnnnnnnnnnnn0...........",
  "............0nnnnnnnnnnnnnnnnn0............",
  ".............00nnnnnnnnnnnnn00.............",
  "...............000nnnnnnn000...............",
  "..................0000000.................."
};
static const char *const mill[] = {
  ".......33.......", "......3333......", ".....333333.....", "....33333333....",
  "...3333333333...", "..333333333333..", "...3000000113...", "...1000000112...",
  "...1000330112...", "...1000330112...", "...1000000112...", "..310000001113..",
  "..310000001113..", "..310000001113..", "..310300030113..", "..310300030113..",
  "..310000001113..", ".31100000011113.", ".31100033011113.", ".31100333311113.",
  ".31100333311113.", ".31100333311113.", ".31100333311113.", "3333333333333333"
};
static const char *const flower[] = {
  "......ww...", ".w...wyw...", "wyw...w..3.", ".w..3.3.33.", ".32.33333..", ".333.333.3."
};
static const char *const grass[] = {"..3.....", "..33..3.", "3.33.33.", ".3333333"};
static const char *const crater[] = {
  "......33333333333......",
  "...33444444444444333...",
  ".33444444444444444433..",
  "3444444444444444444443.",
  ".33344444444444444333..",
  "....223333333333333....",
  ".......222222222......."
};
static const char *const crag[] = {
  "....1111.....", "...122223....", "..12222333...", "..12223333...",
  ".1222333333..", "122233333333.", "2333333333333"
};
static const char *const drift[] = {"....www.....", "..www000ww..", ".ww00000000.", "000000000000"};
static const char *const post[] = {".44.", "4004", "4014", "4014", "4014", "4224", "4014", "4014", "4014", "4014", "4014"};
// Broken seams of rock, fixed in the hillside instead of bent around its outline.
static const char *const soil[] = {
  "................" "................" ".....3333.......",
  "................" "................" "...33344433.....",
  "..55............" "......55........" "..344444444.....",
  "....55555......." "........5......." "...55555555.....",
  "................" "................" "................",
  "................" "................" "................",
  "...........33333" "33.............." "................",
  ".........3333444" "44.............." ".............55.",
  "........34444444" "444............." "..............5.",
  "........44444444" "4444............" "................",
  ".........5555555" "555............." "....55..........",
  "................" "..............55" "5555............",
  "................" "...........555.." "................",
  "................" "................" "................",
  "....33.........." "................" "................",
  "..33443........." "......333......." "................",
  "..44444........." ".....33443......" "........333.....",
  "...5555........." ".....444444....." ".......33444....",
  "................" "......55555....." ".......444444...",
  "................" "................" "........55555...",
  ".............555" "................" "................",
  "..........555..." "................" "................",
  "................" "................" "................",
  "................" "................" "................"
};
static const char *const bestFlag[] = {
  "55555555555555", "5www555www5555", "5www555www5555", "5www555www5555",
  "5555www555www5", "5555www555www5", "5555www555www5", "5www555www5555",
  "5www555www5555", "5www555www5555", "55555555555555"
};

static int wrap(int v, int period) { return v - period * pk_floor((float)v / period); }

static void windmill(int x, int y) {
  pk_art(PK_ART(mill), x - 8, y - 7, 0);
  for (int i = 0; i < 4; i++) {
    float a = pk.frame * .012f + i * pi * .5f + .43f;
    float s = pk_sin(a), c = pk_cos(a);
    for (int j = 0; j < 4; ++j) {
      int u = x + pk_round(c * 17 - j * s), v = y + pk_round(s * 17 + j * c);
      pk_line(x + pk_round(c * (j ? 7 : 0) - j * s), y + pk_round(s * (j ? 7 : 0) + j * c),
              u, v, j == 0 ? LCD4 : j == 3 ? LCD2 : LCD0);
    }
  }
  pk_disc(x, y, 2, LCD4);
  pk_dot(x, y, LCD0);
}

static int ridgeY(int u) {
  return pk_round(4 * pk_sin(u * .039f) + 2 * pk_sin(u * .082f));
}

static void backdrop(int left, int horizon, int land) {
  static const int ridge[] = { 0,-7,-4,-17,-31,-20,-23,-6,-3,-9,-17,-11,-19,-32,-24,-15,-20,-7,1,-5,0 };
  int snow = land == SNOW, dark = land == MOON;
  for (int x = 0; x < PK_W; ++x) {
    int u = wrap(x + left / 9, 320), j = u / 16;
    int step = ridge[j + 1] - ridge[j];
    int dy = ridge[j] + step * (u % 16) / 16;
    int y = horizon + (snow ? dy : dy * 2 / 3);
    int base = dark ? LCD4 : LCD2;
    if (!dark) pk_box(x, horizon - 9, 1, 16, LCD0);
    pk_box(x, y, 1, PK_H, base);
    if (step < 0) {
      int light = dark ? LCD3 : LCD1;
      int h = (u % 16 < 10 ? 9 : 5) + (u % 7 < 4 ? 1 : 3);
      pk_box(x, y, 1, h, light);
    }
    if (!dark) {
      int h = (snow ? -10 : -23) - dy + (u / 4 % 3) * 2;
      if (h > 0) pk_box(x, y, 1, h, step < 0 ? CREAM : LCD0);
    }
  }
  int near = horizon + 11, scroll = pk_floor(left * .24f);
  if (!dark) {
    int gap = land == FOREST ? 12 : 18;
    int first = pk_floor((float)scroll / gap) - 1;
    for (int j = first; j <= first + 2 + PK_W / gap; j++) {
      int n = wrap(j, 11), u = j * gap;
      int x = u - scroll, y = near + ridgeY(u) + 2;
      if (land == MEADOW) {
        if (n == 4 || n == 5 || n == 9 || n == 0) pk_art(PK_ART(tree), x - 9, y - 18, n & 1);
      } else if (land == FOREST) {
        if (n % 4 != 1) pk_art(PK_ART(spruce), x - 11, y - 33 + (n % 5) * 2, 0);
        else pk_art(PK_ART(fir), x - 7, y - 20, 0);
      } else if (n == 4 || n == 5 || n > 7) {
        pk_art(PK_ART(fir), x - 7, y - 20, 0);
      }
    }
    int x = wrap(116 - scroll, 315) - 30;
    int y = near + ridgeY(scroll + x);
    if (land == MEADOW) windmill(x, y - 16);
    if (snow) {
      pk_art(PK_ART(chalet), x - 11, y - 20, 0);
      for (int j = 0; j < 3; j++) {
        int h = (pk.frame / 5 + 5 * j) % 16;
        pk_disc(x - 6 + h / 4, y - 21 - h, h / 7 + 1, LCD0);
      }
    }
  }
  for (int x = 0; x < PK_W; ++x) {
    int u = x + scroll, y = near + ridgeY(u);
    pk_box(x, y, 1, PK_H, land == FOREST || dark ? LCD3 : LCD2);
    if (land == MEADOW) {
      pk_box(x, y, 1, 2, LCD3);
      pk_box(x, y + 3, 1, 4, LCD1);
      if (wrap(u, 19) < 5) pk_dot(x, y + 10, LCD1);
    } else if (snow) pk_box(x, y, 1, 7, LCD0);
    else if (dark) pk_box(x, y + 2, 1, PK_H, LCD4);
  }
}

static int twilight(int land) {
  int day = wrap((int)g.x, REGION * 4);
  int distance = REGION;
  if (land == SNOW) distance = 3 * REGION - day;
  if (land == MEADOW && g.x > REGION) distance = day;
  return (distance < 90) + (distance < 60) + (distance < 30);
}

static void sky(int left, int top, int land, int dusk) {
  int horizon = 70 - (pk.demo ? 9 : 0) - (top + (pk.demo ? 82 : 97)) / 6;
  int sun = 127 + pk_round(16 * pk_cos(left * .00072f)), high = pk_floor(pk_maxf(29, horizon - 36));
  pk_clear(land == MOON ? LCD5 : LCD1);
  if (land == MOON) {
    for (int i = 0; i < 41; ++i) {
      int x = wrap(i * 73 - left / 11, 197), y = 12 + (i * i * 7 + i * 23) % 77;
      if ((pk.frame / 10 + i) % 29 == 0) glint(x, y);
      else pk_dot(x, y, i % 3 ? LCD2 : CREAM);
    }
    pk_art_mid(PK_ART(planet), sun + 17, high, 0);
  } else {
    pk_disc(sun, high, 12, LCD0);
    pk_disc(sun, high, 10, dusk ? LCD0 : GOLD);
    pk_disc(sun, high - 1, 9, CREAM);
    for (int i = 0; i < 3; ++i) {
      int x = wrap(71 + i * 91 - left / 8 - pk.frame / 10, 269) - 41;
      int y = high - 14 + (i == 1 ? 18 : i == 2 ? 8 : 0);
      pk_art(i == 1 ? PK_ART(wisp) : PK_ART(cloud), x, y, i & 1);
      pk_box(x - 10, y + 7, 7, 1, LCD0);
    }
    for (int i = 0; i < 3; ++i) {
      int x = wrap(100 + i * 10 - left / 6 + pk.frame / 5, 222) - 8;
      int y = high + (i == 1 ? -5 : i * 2) - 7, b = ((pk.frame / 8 + i) % 3) - 1;
      pk_line(x, y, x - 2, y + b, LCD3); pk_line(x, y, x + 2, y + b, LCD3);
      pk_dot(x, y + 1, LCD3);
    }
  }
  backdrop(left, horizon, land);
  if (land == MOON) {
    for (int i = 0; i < 3; ++i) {
      int x = wrap(36 + i * 89 - left / 3, 258) - 24;
      pk_art(PK_ART(crater), x, horizon + 22 + (i == 1 ? 10 : 0), 0);
    }
  }
  if (land == SNOW || land == FOREST) for (int i = 0; i < (land == SNOW ? 33 : 8); ++i) {
    int x = wrap(41 * i - left / 2 - pk.frame / 3 + pk_round(4 * pk_sin(pk.frame * .05f + i)), PK_W);
    int y = wrap(i * i * 11 + pk.frame / 2, 116) + PK_HUD;
    if (land == SNOW) pk_box(x, y, i % 3 ? 1 : 2, 1, CREAM);
    else {
      pk_box(x, y, 3, 1, LEAF);
      pk_dot(x + (i + pk.frame / 12) % 3, y - 1, LCD0);
    }
  }
}

static void roadside(int left, int top) {
  int first = pk_floor((left - 40) / 29.0f);
  for (int i = first; i <= first + 9; ++i) {
    int u = i * 29 + 7, x = u - left, y = pk_round(road(u)) - top;
    int land = place(u), j = wrap(i, 9);
    if (land == MOON) {
      if (j % 3 == 1) pk_art(PK_ART(crag), x - 6, y - 6, j & 1);
    } else if (land == SNOW) {
      pk_art(PK_ART(drift), x - 6, y - 3, j & 1);
    } else if (j == 6 && land == MEADOW && pk_absf(slope(u)) < .32f) {
      int lastY = y;
      for (int k = 0; k <= 32; k += 16) {
        y = pk_round(road(u + k)) - top;
        if (k) {
          pk_line(x + k - 15, lastY - 6, x + k, y - 6, LCD3);
          pk_line(x + k - 15, lastY - 7, x + k, y - 7, LCD0);
          pk_line(x + k - 15, lastY - 4, x + k, y - 4, LCD3);
        }
        pk_art(PK_ART(post), x + k - 2, y - 10, 0);
        lastY = y;
      }
    } else if (j == 1 || j == 4 || j == 8) {
      pk_art(PK_ART(flower), x - 5 + ((i + pk.frame / 44) & 1), y - 5, j & 1);
    } else if (j) pk_art(PK_ART(grass), x - 4, y - 3, j & 1);
  }
}

static void ground(int left, int top) {
  static const int fringe[] = {1,1,0,0,0,0,1,1,2,2,2,1,0,0,1,1,1,0,0,0,1,2,3,3,2,2,1,1,0,0,0,1};
  roadside(left, top);
  for (int x = 0; x < PK_W; ++x) {
    int u = x + left, land = place(u);
    int y = pk_round(road(u)) - top, p = wrap(u, 32), f = fringe[p];
    int cap = land == SNOW ? CREAM : LCD0;
    int turf = land == SNOW ? LCD0 : land == MOON ? LCD2 : land == FOREST ? LCD3 : LEAF;
    pk_box(x, y, 1, PK_H, LCD4);
    pk_box(x, y, 1, 9 + f, LCD5);
    pk_box(x, y + 1, 1, 6 + f, turf);
    pk_box(x, y + 1, 1, 2 - (f == 2), cap);
    if (p == 4 || p == 5 || p == 16 || p == 24 || p == 25) pk_dot(x, y + 4, land < SNOW ? LCD4 : LCD3);
    if (land != SNOW) pk_box(x, y + 6 + f, 1, 2, LCD3);
    else {
      pk_box(x, y + 7 + f, 1, 1 + f, LCD2);
      if (p == 21 || p == 24) pk_box(x, y + 8, 1, 7 - (p - 21), LCD0);
    }
    if (pk_absf(u - g.x) < 18 && g.y + 25 > y + top) pk_box(x, y + 1, 1, 2, LCD4);
    int a = wrap(u, 48), b = wrap(y + top + 12, 24);
    for (int j = y + 12; j < PK_H; ++j) {
      char c = soil[b][a];
      if (c != '.') pk_dot(x, j, c - '0');
      if (++b == 24) b = 0;
    }
  }
  int record = pk.best == g.recordScore ? g.recordMetres : pk.best;
  if (record > 0 && record < (left + PK_W) / METRE + 1) {
    int x = record * METRE - left;
    if (x > -16 && x < PK_W) {
      int y = pk_round(road(left + x)) - top;
      pk_box(x, y - 36, 2, 36, LCD5);
      pk_art(PK_ART(bestFlag), x, y - 35 + (pk.frame / 18 % 2), 0);
      pk_disc(x, y - 37, 2, GOLD);
    }
  }
}

static void draw(void) {
  int left = pk_round(g.x) - 57, top = pk_round(g.camera);
  int land = place((int)g.x), dusk = twilight(land);
  int dark = land == MOON || dusk >= 2;
  sky(left, top, land, dusk);
  // Dusk and dawn come in steps. Only the backdrop changes brightness.
  for (int i = 0; i < dusk; ++i) pk_dim(0, PK_HUD, PK_W, PK_H - PK_HUD);
  ground(left, top);
  treats(left, top, dark);
  pk_bits_draw(left, top);
  pickupTruck(left, top, dark);
  for (int i = 0; i < 4; ++i) {
    Prize p = g.prizes[i];
    if (!p.life) continue;
    int x = pk_round(p.x), y = pk_round(pk_maxf(13, p.y));
    for (int k = 0; k < 5; ++k) {
      int dx = (k == 0) - (k == 1), dy = (k == 2) - (k == 3);
      int c = k == 4 ? p.color : LCD5;
      pk_sign(x - 6 + dx, y + dy, '+', c);
      pk_num(x + dx, y + dy, p.value, c);
    }
  }
  hud();
}

const PkGame pk_hill_hopper = {
  "hill-hopper", "HILL HOPPER", "Gas to drive, steer in the air to land well.", PK_WHEEL,
  .start = start, .step = step, .draw = draw, .bot = bot
};
