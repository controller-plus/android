// MOON LANDER
#include "../pocket.h"

enum { MOON, ICE, LAVA, PORT, WIDTH = 544, FEET = 16, STOPS = 3, SERVICE = 96 };
typedef struct { int x, y, half; } Pad;
typedef struct { int x, y, can, taken; } Pickup;
typedef struct { int x, y, value, life; } Score;
typedef struct { int x, vent, offset, pass; } Hazard;
typedef struct {
  float x, y, vx, vy, roll, pitch, power, fuel, camera;
  int time, trip, world, stop, hull, safe, halt, wreck, dock, launch, stars, chain;
  int ignition, edge, tick, lift, glow, loose, transfer;
  int burstAt, buffer, warning;
  float lever;
  int shower, showerSize, nextShower;
  Hazard hazard[STOPS];
  Pickup comet[3];
  Pad pad[STOPS];
  Pickup cargo[12];
  int count;
  Score points[5];
  int next;
  uint8_t floor[WIDTH];
} Flight;
static Flight g;

static float difficulty(void) { return pk_minf(1, (g.trip * 3 + g.stop) / 14.f); }
static float gravity(void) { return .0062f + difficulty() * .0032f; }
static int view(void) { return pk_round(g.camera); }
static int ground(int x) { return g.floor[(int)pk_clamp(x, 0, WIDTH - 1)]; }
static int sign(float x) { return x < 0 ? -1 : 1; }
static float axis(float x) { return sign(x) * pk_clamp((pk_absf(x) - .055f) / .63f, 0, 1); }

static int deck(int x) {
  for (int i = 0; i < STOPS; ++i)
    if (pk_absf(x - g.pad[i].x) <= g.pad[i].half) return i;
  return -1;
}

static int surface(int x) {
  int i = deck(x);
  return i < 0 ? ground(x) : g.pad[i].y;
}

static void item(int x, int y, int can) {
  g.cargo[g.count++] = (Pickup){ x, y, can, 0 };
}

// A short release from the carrier, then two longer hops across the same valley.
static void valley(void) {
  g.world = g.trip % 4;
  g.stop = g.count = 0;
  g.camera = 0;
  g.x = 46;
  g.y = 39;
  g.vx = .33f;
  g.vy = g.roll = g.pitch = g.power = 0;
  g.tick = g.edge = g.ignition = g.shower = g.lift = g.launch = g.warning = 0;
  for (int i = 0; i < 5; ++i) g.points[i].life = 0;
  int first = g.trip == 0;
  int half = 24 - pk_round(8 * difficulty());
  g.pad[0] = (Pad){ first ? 77 : pk_range(137, 161), first ? 91 : pk_range(90, 101), first ? 31 : half };
  g.pad[1] = (Pad){ pk_range(266, 306), pk_range(93, 103), half - 1 };
  if (g.world == PORT) {
    // A full revolution must clear the landing feet on both sides.
    g.pad[0].x = pk_range(163,170);
    g.pad[1].x = pk_range(300,308);
  }
  g.pad[2] = (Pad){ pk_range(466, 501), pk_range(86, 97), half - 2 };

  // A two-pixel terrace at each change in slope keeps the rim legible at speed.
  static const int heights[] = { 94,101,114,109,112,98,87,97,112,108,115,111,106,94,88,108,112,105,96 };
  for (int x = 0; x < WIDTH; ++x) {
    int k = x / 32;
    int h = pk_round(pk_mix(heights[k], heights[k+1], (x % 32) / 32.f));
    if (g.world == LAVA) h = 112;
    if (g.world == PORT) h = 102 + ((x / 32) % 3) * 7;
    for (int i = 0; i < STOPS; ++i) {
      Pad d = g.pad[i];
      float e = pk_clamp((pk_absf(x - d.x) - d.half) / 19, 0, 1);
      h = pk_round(pk_mix(pk_maxf(h, d.y + 11), h, e));
    }
    g.floor[x] = (uint8_t)(h & ~1);
  }
  if (first) item(80, 56, 0);
  for (int i = 0; i < STOPS; ++i) {
    if (!i && first) continue;
    int a = i ? g.pad[i-1].x : 34, dist = g.pad[i].x - a;
    int x = a + dist * (g.world == PORT ? 50 : 61) / 100;
    g.hazard[i] = (Hazard){ x, a + dist*34/100, pk_range(0,263), 0 };
    item(a + dist / 4, pk_range(40, 50), 0);
    item(a + dist * (g.world == PORT ? 71 : 42) / 100, pk_range(56, 61), 1);
    item(a + dist * 4 / 5, pk_range(43, 57), 0);
  }
  pk_bits_clear();
}

static void start(void) {
  g = (Flight){ .hull = 3, .fuel = 100, .nextShower = 20*60 };
  valley();
}

static float bob(int i) { return 2 * pk_sin(.06f * g.time + 1.7f * i); }
static float stress(void) {
  float d = difficulty();
  // The carrier's first drop needs only a short braking burn.
  float fall = g.vy / ((!g.trip && !g.stop) ? .596f : .56f - d * .15f);
  float slide = pk_absf(g.vx) / (.47f - d * .15f);
  return pk_maxf(fall, pk_maxf(slide, pk_absf(g.roll) / (.76f - d * .19f)));
}

static void award(int x, int y, int n) {
  g.points[g.next++ % 5] = (Score){ x, y, n, 49 };
  pk_add(n);
}

static void collect(void) {
  for (int i = 0; i < g.count; ++i) {
    Pickup *a = &g.cargo[i];
    if (a->taken) continue;
    float dx = g.x - a->x, dy = g.y + 2 - a->y - bob(i);
    if (dx*dx + dy*dy > 18*18) continue;
    a->taken = 1;
    if (a->can) g.fuel = pk_minf(100, g.fuel + 32);
    g.glow = 10;
    award(a->x, a->y - 13, a->can ? 35 : 20);
    pk_burst(a->x, a->y, 11, 1.04f, CREAM, a->can ? AQUA : GOLD);
    pk_sound(a->can ? S_POWER : S_COIN);
    pk_buzz(PK_LIGHT);
  }
}

static void bump(void) {
  g.vy = -.84f;
  g.vx *= .46f;
  if (g.safe) return;
  --g.hull;
  g.chain = 0;
  g.safe = 120;
  g.halt = 4;
  g.power = 0;
  g.loose = 32;
  if (g.hull) {
    int side = g.x-view()>49 ? -27 : 27;
    g.points[g.next++ % 5] = (Score){ pk_round(g.x)+side, pk_round(g.y)-8, -1, 41 };
  }
  pk_buzz(PK_HEAVY);
  pk_burst(g.x, g.y + 12, 22, 1.6f, ORANGE, CREAM);
  if (g.hull) pk_sound(S_HURT);
  else {
    g.wreck = 1;
    pk_sound(S_BOOM);
    pk_burst(g.x, g.y, 52, 2.25f, GOLD, RED);
    pk_burst(g.x, g.y, 23, 1.55f, LCD0, LCD4);
  }
}

// The same moving endpoints drive the drawing, collision and close-pass bonus.
typedef struct {
  float x, y, u, v;
  int phase;
} Motion;

static Motion obstacle(int i) {
  int t = g.tick + g.hazard[i].offset;
  float x = g.hazard[i].x, y;
  float rate = 1 + pk_minf(5, g.trip) * .064f;
  if (g.world == ICE) {
    int phase = t % 264;
    float fall = pk_maxf(0, phase-198);
    y = pk_minf(28, 8 + phase*.36f) + fall*fall*.026f;
    return (Motion){ x,y, x,y,phase };
  }
  if (g.world == PORT) {
    float a = t * .019f * rate;
    float u = x + 32 * pk_sin(a), v = 83 - 32 * pk_cos(a);
    return (Motion){ x,83,u,v,t };
  }
  if (g.world == LAVA) {
    x += 11 * pk_sin(t * .022f * rate);
    y = 64 + 10 * pk_cos(t * .029f * rate);
  } else {
    x += 10 * pk_cos(t * .024f);
    y = 68 + 6 * pk_sin(t * .044f * rate);
  }
  return (Motion){ x,y, x,y,t };
}

static int steam(int i) {
  int t = (g.tick + g.hazard[i].offset) % 206;
  if (t < 90) return 0;
  return (int)pk_minf(58, pk_minf((t-90)*2, (206-t)*3));
}

static void hazards(void) {
  for (int i = g.trip ? 0 : 1; i < STOPS; ++i) {
    Hazard *a = &g.hazard[i];
    Motion h = obstacle(i);
    if (g.world == ICE) {
      int y = ground(a->x);
      if (h.phase == 136 && pk_absf(g.x - h.x) < 72) pk_sound(S_TICK);
      if (h.y >= y-4) {
        if (h.y - (h.phase-198)*.052f < y-4) {
          pk_burst(h.x, y-3, 12, 1.5f, AQUA, LCD0);
          if (pk_absf(g.x-h.x)<76) pk_sound(S_HIT);
        }
        continue;
      }
    }
    if (g.world == LAVA && steam(i) > 10 && pk_absf(g.x - a->vent) < 11 && g.y + 11 > 112 - steam(i)) {
      g.vy = pk_maxf(-.72f, g.vy - .013f);
      if (g.time%6 == 0) pk_puff(g.x,g.y+13,2,LCD0);
      if (!g.lift) { pk_sound(S_WHOOSH); pk_buzz(PK_LIGHT); }
      g.lift = 18;
    }
    float x = g.x, y = g.y + 2;
    float dx = h.u-h.x, dy = h.v-h.y;
    float s = pk_clamp(((x-h.x)*dx + (y-h.y)*dy) / (dx*dx+dy*dy+.01f),0,1);
    float ex = x-(h.x+s*dx), ey = y-(h.y+s*dy);
    float dist = ex*ex + ey*ey;
    if (g.world==PORT && y>h.y && pk_absf(x-h.x)<7) dist = 0;
    int r = g.world == ICE ? 10 : g.world == PORT ? 9 : 13;
    if (dist < r*r && !g.safe) {
      a->pass = 2;
      bump();
      g.vx = sign(ex)*.51f;
      if (g.world == ICE && ey > 0) g.vy = .16f;
    } else if (!a->pass && !g.safe && dist < (r+9)*(r+9)) a->pass = 1;
    else if (a->pass == 1 && dist > (r+11)*(r+11)) {
      a->pass = 2;
      award(pk_round(g.x),pk_round(g.y)-21,50);
      pk_burst(g.x-9,g.y,7,.88f,GOLD,CREAM);
      pk_sound(S_GEM);
      pk_buzz(PK_LIGHT);
    }
  }
}

// Later, a little shower of bonus stars crosses even a very slow player's sky.
static void shower(void) {
  if (g.time >= g.nextShower && !g.dock && !g.transfer &&
      (pk_absf(g.x-g.pad[g.stop].x)>65 || g.time>g.nextShower+240)) {
    g.shower = 1;
    g.showerSize = g.time < 45*60 ? 1 : g.time < 80*60 ? 2 : 3;
    g.nextShower = g.showerSize == 1 ? 45*60 : g.showerSize == 2 ? 80*60 : g.time+20*60;
    for (int j = 0; j < g.showerSize; ++j)
      g.comet[j] = (Pickup){ view()+PK_W+10+j*24, 36+j*11, 0,0 };
    pk_sound(S_SELECT);
  }
  if (!g.shower) return;
  for (int j = 0; j < g.showerSize; ++j) {
    Pickup *p = &g.comet[j];
    p->x -= (1 + (g.shower % 4 == 0));
    if (g.shower % 9 == 0) ++p->y;
    if (!p->taken && !g.dock && !g.transfer &&
        pk_absf(g.x-p->x)<15 && pk_absf(g.y-p->y)<16) {
      p->taken = 1;
      award(p->x,p->y-17,75);
      pk_burst(p->x,p->y,15,1.2f,GOLD,CREAM);
      pk_sound(S_GEM);
      pk_buzz(PK_LIGHT);
    }
  }
  if (++g.shower > 320) g.shower = 0;
}

static void land(void) {
  Pad p = g.pad[g.stop];
  float speed = stress();
  g.stars = speed < .43f ? 3 : speed < .74f ? 2 : 1;
  g.chain = g.stars == 3 ? (int)pk_minf(5, g.chain + 1) : 0;
  int value = (60 + 40 * g.stars + (int)(g.fuel / 4)) * (g.chain ? g.chain : 1);
  award(pk_round(g.x), p.y - 52, value);
  g.dock = SERVICE;
  g.shower = 0;
  g.halt = 3;
  g.y = p.y - FEET;
  g.vx = g.vy = g.roll = g.power = 0;
  g.loose = 0;
  pk_burst(g.x, p.y - 2, 18, 1.13f, LCD0, GOLD);
  pk_sound(g.stars == 3 ? S_WIN : S_GEM);
  pk_buzz(PK_MEDIUM);
}

static void unload(void) {
  Pad p = g.pad[g.stop];
  g.x = pk_toward(g.x, p.x, .7f);
  g.fuel = pk_minf(100, g.fuel + 1.75f);
  if (g.dock == 53) { pk_sound(S_SELECT); pk_buzz(PK_LIGHT); }
  if (g.dock == 12) pk_sound(S_TICK);
  if (--g.dock) return;
  if (g.stop == STOPS-1) {
    g.transfer = 60;
    g.shower = 0;
    g.vy = -.46f;
  } else {
    ++g.stop;
    // The platform's springs lift the feet clear before the next burn.
    g.vy = -.65f;
    g.vx = .24f;
    g.launch = 24;
    g.edge = 0;
    pk_puff(g.x, p.y - 1, 9, LCD0);
  }
  pk_sound(S_JUMP);
  pk_buzz(PK_LIGHT);
}

static void contact(void) {
  Pad p = g.pad[g.stop];
  float dx = pk_absf(g.x - p.x);
  if (dx <= p.half) g.edge = 6;
  else if (g.edge) --g.edge;
  int x = pk_round(g.x);
  float feet = g.y + FEET;
  if (feet >= p.y && dx <= p.half + .5f && feet-p.y > 5) {
    // A late, low approach meets the side of the platform, not its roof.
    int side = sign(g.x - p.x);
    g.x = p.x + side*(p.half+1);
    if (pk_absf(g.vx) > .62f) bump();
    g.vx = side*.24f;
    g.vy = pk_minf(g.vy,-.31f);
    return;
  }
  if (feet >= p.y && (dx <= p.half + .5f || (g.edge && dx <= p.half+3))) {
    if (g.vy < 0) return;
    g.y = p.y - FEET;
    if (stress() <= 1) land();
    else bump();
    return;
  }
  int y = surface(x);
  if (feet < y || g.vy < 0) return;
  g.y = y - FEET;
  int old = deck(x) >= 0 && deck(x) < g.stop;
  if (stress() <= 1 && (old || g.world != LAVA)) {
    // A soft miss on solid ground gives a second approach.
    g.vy = -.8f;
    g.vx = old ? .65f : g.vx*.6f;
    pk_puff(g.x,y-1,6,LCD1);
    pk_buzz(PK_LIGHT);
    g.launch = 24;
    pk_sound(S_BOUNCE);
  } else bump();
}

static void physics(const PkPad *in) {
  float roll = axis(in->roll);
  float lever = pk_clamp(in->throttle / .7f, 0, 1);
  if (g.buffer && g.power < .02f) lever = pk_maxf(lever, g.lever);
  g.buffer = 0;
  if (lever > .08f && g.power < .02f && g.fuel > 0) {
    g.ignition = 6;
    if (g.time >= g.burstAt) {
      pk_sound(S_WHOOSH);
      g.burstAt = g.time + 26;
    }
  }
  if (g.ignition) {
    --g.ignition;
    if (lever < .02f) lever = .18f;
  }
  g.power = g.fuel > 0 ? lever : 0;
  g.fuel = pk_maxf(0, g.fuel - (.21f + difficulty() * .1f) * g.power);
  if (g.fuel < 19 && g.time % 52 == 0) pk_sound(S_TICK);

  g.roll = pk_mix(g.roll, roll, .22f);
  g.pitch = pk_mix(g.pitch, axis(in->pitch), .15f);
  float thrust = g.power * .0188f;
  g.vx += g.roll * thrust * 1.16f;
  g.vy += gravity() - thrust * (1 - .18f * g.roll * g.roll + .10f * g.pitch);
  g.vx *= .985f + .008f * pk_absf(g.roll);
  g.vx = pk_clamp(g.vx, -1.26f, 1.26f);
  g.vy = pk_clamp(g.vy * .998f, -1.08f, 1.45f);
  g.x += g.vx;
  g.y += g.vy;
  if (g.x < 15 || g.x > WIDTH - 16) {
    g.vx *= -.38f;
    g.x = pk_clamp(g.x, 15, WIDTH - 16);
  }
  if (g.y < 26) { g.y = 26; g.vy = pk_maxf(g.vy, 0); }

  // Give the pilot time to burn before a steep descent turns the feet red.
  int height = surface(pk_round(g.x)) - pk_round(g.y) - FEET;
  if (!g.warning && g.vy > .41f && height < 34) {
    g.warning = 1;
    pk_sound(S_TICK);
  }
  if (g.vy < .20f) g.warning = 0;

  if (g.power > .1f) {
    if (g.time % 4 == 0) pk_puff(g.x - g.roll * 10, g.y + 13 + g.power * 9, 1, LCD2);
    if (height < 14 && g.time % 3 == 0) {
      int side = g.time%2 ? -1 : 1;
      pk_puff(g.x + side*pk_range(5,13),surface(pk_round(g.x))-2,1,LCD0);
    }
  }
  collect();
  hazards();
  if (!g.halt) contact();
}

static void step(const PkPad *in) {
  // Remember a flick through impact stop or the final few steps of unloading.
  if (g.buffer) --g.buffer;
  if (in->throttle > .06f && (g.halt || g.dock)) {
    g.lever = pk_clamp(in->throttle/.7f, 0, 1);
    g.buffer = 6;
  }
  if (g.halt) { --g.halt; return; }
  ++g.time;
  pk_bits_step();
  for (int i = 0; i < 5; ++i) if (g.points[i].life) --g.points[i].life;
  if (g.wreck) {
    if (g.wreck == 11 || g.wreck == 20) {
      pk_burst(g.x + (g.wreck == 11 ? 11 : -10),g.y-5,16,1.3f,GOLD,ORANGE);
      pk_sound(S_HIT);
    }
    if (++g.wreck == 60) pk_over();
    return;
  }
  if (g.safe) --g.safe;
  if (g.glow) --g.glow;
  if (g.loose) --g.loose;
  if (g.launch) --g.launch;
  if (g.lift) --g.lift;
  ++g.tick;
  shower();
  if (g.transfer) {
    g.power = 1;
    g.y += g.vy;
    g.vy -= .046f;
    if (g.time%2 == 0) pk_puff(g.x,g.y+24,2,LCD0);
    if (--g.transfer == 0) {
      ++g.trip;
      valley();
    }
    return;
  }
  if (g.dock) unload();
  else physics(in);
  float to = pk_clamp(g.x + g.vx * 22 - 80, 0, WIDTH - PK_W);
  g.camera = pk_mix(g.camera, to, .065f);
}

// Fly a shallow arc. Look through the turn, brake, then ease off over the pad.
static void bot(PkPad *p) {
  if (g.dock || g.wreck || g.transfer) return;
  Pad d = g.pad[g.stop];
  float dx = d.x - g.x, distance = pk_absf(dx);
  float vx = pk_clamp(dx * .022f, -.87f, .87f);
  float cruise = 42;
  if (g.trip || g.stop) {
    Motion h = obstacle(g.stop);
    float ahead = g.hazard[g.stop].x - g.x;
    if (g.world == ICE) {
      cruise = 53;
      // Brake outside the fall line when a shard starts to rattle.
      if (h.phase > 140 && h.phase < 244 && ahead > 24 && ahead < 61)
        vx = pk_minf(vx, (ahead-33)*.04f);
    } else if (g.world == PORT || g.world == LAVA) cruise = ahead > -26 ? 33 : 45;
    else cruise = 45;
  }
  float roll = pk_clamp((vx - g.vx) * 3.6f + vx * .76f, -.92f, .92f);
  if (distance < 8) roll *= .48f;
  float target = pk_mix(d.y - FEET + 13, cruise, pk_clamp((distance - 6) / 45, 0, 1));
  float vy = pk_clamp((target - g.y) * .014f, -.58f, .43f);
  if (distance < 24) vy = pk_minf(vy, (d.y - FEET - g.y) * .011f + .15f);
  float burn = (gravity() + (g.vy - vy) * .095f) / (.0188f * (1 - .18f * roll * roll));
  if (g.trip == 0 && !g.stop && g.tick < 20) { burn = .26f; roll = .54f; }
  p->throttle = .7f * pk_clamp(burn, 0, 1);
  p->roll = sign(roll) * (.055f + .63f * pk_absf(roll));
}

// The window stays round as the chassis banks. Its centre moves with the pilot.
static const char *const cabin[] = {
  "........0000000........",
  "......00wwwwwww00......",
  ".....0www000000110.....",
  "....0ww055555555210....",
  "...0ww5waaaaaabb5210...",
  "..0ww5wwa555555bn5210..",
  "..0w5ww55wwwwww55n510..",
  ".0w05aa5ww0000005nb510.",
  ".0w5aa5w0555555505n520.",
  ".015ab5w5kkksssk55n520.",
  ".015ab55kssssssss5n520.",
  ".025bb55sssssssss5n520.",
  ".025nb55sssssssss5n520.",
  "..025nb5sssssssss5520..",
  "..015nn5sssssssss5520..",
  "...025nn55sssss55520...",
  "....0255nn55555n5520...",
  "....0155555555555210...",
  ".....05srrrrrrrrd50....",
  "......5rrrdddddd55.....",
  ".......5555555555......"
};
// Move the tanks and feet on their mounts so no line of the face gets resampled.
static const char *const tank[] = {
  "...0000..",
  "..0www10.",
  ".0wwyyy10",
  "0wwyyyoo0",
  "0wyyoooo0",
  "0yo555oo0",
  "0o5waa5k0",
  "015abb510",
  ".0555550.",
  "..01110.."
};
static const char *const hull[] = {
  "..055555555555550..",
  ".0wwyyyyyyyyyyyyo0.",
  "0wyyyyyyyyyyyyyyyo0",
  "0yyooooooooooooooo0",
  "01o5555555555555o10",
  ".00512225552221500.",
  "...0555555555550...",
  "....00011111000...."
};
static const char *const foot[] = {
  "..00000..", ".05gggg50", "05gggggg0", "555555555"
};
static const char *const scarf[][6] = {
  {"...5555.........", ".55srrr55...555.", "5rrrrrrrr555rrr5",".5ddd55rrrrrrrd5","..55...55dddd55.",".........5555..."},
  {".......5555.....", "....555rsrr55...", "..55rrrrrrrrr555",".5rrrd5555rrrrr5","5rrd5.....55dd5.",".555........55.."},
  {"....55555.......", ".555srrrr55.....","5rrrrrrdrrr5555.",".55dd55ddrrrrrr5","...55..55dddd55.",".........5555..."}
};
static const char *const jet[] = {
  ".oywwwwyo.", ".oywaawyo.", "ooywwwwyoo", ".oyywwyyo.", ".oyywwyyo.",
  "..oywwyo..", "..oyyyyo..", "...oyyo...", "...oyyo...", "....oo...."
};
static const char *const star[] = {
  ".....w.....", "....wyw....", "....wyw....", "wwwwywywww0", "wyyyyyyyyyo",
  ".wyywyyyyo.", "..0yyyyyo..", "..wyyoyyo..", ".0yyo5oyo0.", ".woo...oo0."
};
static const char *const fuel[] = {
  "....00000..", ".0000w5500.", ".0w0500050.", "0waaaaaab50", "0abbbbwbn50", "0abbbwwbn50",
  "0abbwwbbn50", "0abwwwwwn50", "0abbbwwbn50", "0abbwbbnn50", "0bbbbbnnn50", ".000000000."
};

static void sparkle(int x, int y, int r, int c) {
  pk_box(x-r, y, r*2+1, 1, c);
  pk_box(x, y-r, 1, r*2+1, c);
  pk_dot(x, y, CREAM);
}

static void outlined(PkArt a, int x, int y, int flags) {
  int ink = flags | PK_FLASH(LCD5);
  pk_art(a,x+1,y,ink); pk_art(a,x-1,y,ink);
  pk_art(a,x,y+1,ink); pk_art(a,x,y-1,ink);
  pk_art(a,x,y,flags);
}

static void pickups(void) {
  if (g.shower && !g.dock) for (int j = 0; j < g.showerSize; ++j) {
    Pickup a = g.comet[j];
    if (a.taken) continue;
    int x = a.x - view(), y = a.y;
    pk_line(x,y,x+18,y-2,ORANGE);
    pk_line(x,y,x+9,y-1,CREAM);
    outlined(PK_ART(star),x-5,y-5,0);
    sparkle(x+11,y+1,1,GOLD);
  }
  for (int i = 0; i < g.count; ++i) if (!g.cargo[i].taken) {
    int x = g.cargo[i].x - view(), y = g.cargo[i].y + pk_round(bob(i));
    if (x < -10 || x > PK_W + 10) continue;
    if (g.dock && pk_absf(g.x-g.cargo[i].x)<32) continue;
    outlined(g.cargo[i].can ? PK_ART(fuel) : PK_ART(star), x-5, y-5, 0);
    if ((g.time / 9 + i) % 5 < 2) sparkle(x-6, y-5, 1, GOLD);
  }
}

static void pilot(int x, int y) {
  int blink = g.time % 173 < 7 && g.time > 8;
  int fall = g.vy > .42f;
  int look = g.roll > .35f ? 1 : g.roll < -.35f ? -1 : 0;
  for (int i = -1; i <= 1; i += 2) {
    int u = x + i * 2 + look;
    if (g.loose) {
      pk_line(u-1,y-1,u+1,y+1,LCD5);
      pk_line(u+1,y-1,u-1,y+1,LCD5);
    } else if (g.dock || g.glow) {
      pk_dot(u-1,y,LCD5); pk_dot(u,y-1,LCD5); pk_dot(u+1,y,LCD5);
    } else if (blink) pk_box(u-1,y,2,1,LCD5);
    else {
      pk_box(u,y-1,1,2,LCD5);
      if (fall) pk_dot(u-i,y-2,LCD5);
    }
    pk_dot(x+i*3,y+1,ORANGE);
  }
  if (fall || g.loose) pk_box(x,y+1,2,2,LCD5);
  else if (g.dock || g.glow) {
    pk_box(x-1,y+1,3,1,LCD5);
    pk_dot(x,y+2,WINE);
  } else pk_dot(x+look,y+1,BROWN);
}

static void ship(void) {
  int x = pk_round(g.x) - view(), y = pk_round(g.y);
  int h = surface(view()+x), gap = h - y - FEET;
  int bank = pk_round(g.roll * 4);
  int squash = g.dock > SERVICE-8 || g.loose > 27 ? 3 : g.dock && g.time / 23 % 2 ? 1 : 0;
  int lamp = stress() > 1 || g.loose > 23 ? RED : LEAF;
  int burn = pk_round(14*g.power);
  int stride = g.time / 5 % 4;
  int r = (int)pk_clamp(12 - gap / 5, 3, 12);
  pk_dim(x-r, h, r*2, 2);
  if (burn && gap < 22) {
    int w = (22 - gap) / 3 + burn / 3;
    pk_box(x-w-bank, h, 2*w+1, 1, GOLD);
    pk_box(x-w/2-bank, h, w+1, 1, CREAM);
  }
  if (burn) {
    int len = burn + 5 + (g.time / 3 % 3);
    for (int k = 0; k < len && y + 11 + k < h; ++k) {
      int off = bank * (10+k) / 10;
      PkArt row = { &jet[k*10/len], 1 };
      pk_art(row, x-off-5, y+11+k, 0);
    }
  }
  int bottom = y+7+squash;
  int face = x+pk_round(bank*.65f), cy = y+squash;
  if (g.launch) {
    int streak = g.launch/5;
    for (int j=-1; j<=1; j+=2) pk_box(x+j*8,y+16,1,streak,LCD0);
  }
  int flip = g.vx < -.08f || g.roll < -.25f;
  int f = stride == 3 ? 1 : stride;
  pk_art(PK_ART(scarf[f]), face+(flip ? 6 : -22),cy-3+(flip?bank:-bank)/2,flip?PK_FLIP_X:0);
  pk_art(PK_ART(hull),x-9-bank/2,bottom-3,0);
  for (int i = -1; i <= 1; i += 2) {
    int u = x+13*i-bank, v = y+FEET+i*bank;
    int mount = x+10*i-bank/2, top = cy+i*bank;
    for (int j = -1; j <= 1; ++j)
      pk_line(u+j,v-3,mount+j,top+7,j == 0 ? CREAM : LCD5);
    pk_art(PK_ART(tank),mount-4,top,0);
    pk_art(PK_ART(foot),u-4,v-4,0);
    pk_box(u-2,v-3,5,1,lamp);
    pk_box(u-3,v-2,6,1,lamp);
    if (burn > 3) pk_box(mount-2,top+9,4,1,burn>9?CREAM:GOLD);
  }
  if (burn) {
    pk_box(x-bank-4,bottom+3,9,2,ORANGE);
    pk_box(x-bank-3,bottom+3,7,1,GOLD);
    pk_box(x-bank-2,bottom+4,5,1,CREAM);
  }
  pk_art(PK_ART(cabin),face-11,cy-14,0);
  pilot(face+1,cy-2);
  if (g.safe) {
    for (int j = 0; j < 3; ++j) {
      float a = g.time * .06f + 2.094f*j;
      sparkle(x + pk_round(20*pk_cos(a)), y + pk_round(17*pk_sin(a)), 1, AQUA);
    }
  }
}

// Each little fireball cools to a scalloped smoke ring at a different time.
static const char *const blast[] = {
  "......ooooo......", "...oooyyyyyo.....", "..oyyywywwwyooo..", "..oywwwwwwwwyyo..",
  ".oywwwwwwwwwwyo..", "roywwwwwwwwwwyyo.", "oywwwwwwwwwwwwyyo", "oywwwwwwwwwwwyyyo",
  "roywwwwwwwwwyyyro", ".oyywwwwwwwwyyro.", "..royyywwyyyyro..", "..royyyyyyoyyo...",
  "...rroroyyorr....", "......rooor......"
};
static const char *const smoke[] = {
  ".....0000......", "..0000111000...", ".001111221100..", "01122233321110.",
  "012233...322110", "12233.....32210", ".233......43210", ".1233.....4322.",
  "12234...443322.", ".233344433322..", "..2333332233...", "....22223......"
};
static void explosion(void) {
  int x = pk_round(g.x)-view(), y = pk_round(g.y), t = g.wreck;
  for (int i=0; i<7; ++i) {
    int age = t-i*3;
    if (age < 0 || age>35) continue;
    float a = i*2.4f;
    float r = !i ? 0 : 6 + age*.45f;
    int u = x + pk_round(r*pk_cos(a)), v = y + pk_round(r*pk_sin(a)) - age/2;
    if (age<4) pk_art(PK_ART(blast),u-8,v-6,PK_FLASH(CREAM));
    else if (age<16) pk_art(PK_ART(blast),u-8,v-6,i%2);
    else if (age<30) pk_art(PK_ART(smoke),u-7,v-6,i%2);
    else sparkle(u,v,1,LCD1);
  }
  if (t<29) {
    pk_art(PK_ART(foot),x-9-t,y-4-t*(28-t)/15,t/6%2?PK_FLIP_Y:0);
    pk_art(PK_ART(tank),x+3+t,y-9-t*(24-t)/13,t/4%2?PK_FLIP_Y:0);
  }
}

// The high coast, the cloud spiral and the night side are separate patches of colour.
static const char *const earth[] = {
  "..............aaaaaaaaa..............",
  "...........aaawwwwaaaaaaaa...........",
  ".........aawwwaaaabbbbaaaaba.........",
  ".......aawwaaaaaaggggggbbbbbba.......",
  "......awaaabgggggggggbbbbbbbbbn......",
  ".....awaabgggggggggbbbbbbbbbbgbn.....",
  "....awaagggggggggggggbbbbaabgggbn....",
  "...awaaggggggggggggbbbaawwwwaaggbn...",
  "...awaggggggggggggbbawwabbbaaaabnn...",
  "..awabgggggggggggbbaawbbbbbbbbbbbnn..",
  "..aabgggggggbggbbbaawbbbbbbbbbbbbnn..",
  ".aawaaaggggbbbbbbbbaaaabbbbbbbbbbbnn.",
  ".awwwwwwaaabbbbbbbbbbbbbbgggggbbbbnn.",
  ".aaabbbawwwwaabbbbaabbbgggggggggbnnn.",
  "aabbggggbbbaaawwwwaabbgggggggggggbnnn",
  "aabbbggggbbbbbbbaabbbggggggggggggbnnn",
  "aabbbbgggggbbbbbbbbbggggggggggggbnnnn",
  "abbbbbbggggggggbbbbbbggggggggggbnnnnn",
  "abbbbbbgggggggggbbbbbbbbbgggggbbnnnnn",
  "abbbbbggggggggggggbbbbbbbgggggbnnnnnn",
  "abbbbbgggggggggggbbbbbbbbgggggbnnnnnn",
  "abbbbbbbggggggggbbbaabbbbggggbnnnnnnn",
  "abbbbbbbgggggggbbawwwaabbgggbnnnnnnnn",
  ".bbbaabbbgggggbbaawbaaaabbbnnnnnnnnn.",
  ".bbaawwaabgggbbbawbbbbbaaannnnnnnnnn.",
  ".bbbaaaawwwwaaabbaaabbbbbbnnnnnnnnnn.",
  "..bbbbaabggbaaawwwwwaaabnnnnnnnnnnn..",
  "..bbbbbbbggbbbbbbaaaaaabnnnnnnnnnnn..",
  "...bbbbbbggbbbbbbbbbbnnnnnnnnnnnnn...",
  "...bbbbbbbgbbbbbbbnnnnnnnnnnnnnnnn...",
  "....bbbbbbbbbbbnnnnnnnnnnnnnnnnnn....",
  ".....bbbbbbnnnnnnnnnnnnnnnnnnnnn.....",
  "......bnnnnnnnnnnnnnnnnnnnnnnnn......",
  ".......nnnnnnnnnnnnnnnnnnnnnnn.......",
  ".........nnnnnnnnnnnnnnnnnnn.........",
  "...........nnnnnnnnnnnnnnn...........",
  "..............nnnnnnnnn.............."
};
static const char *const carrier[] = {
  ".....................0...............................",
  ".....................2.....000000....................",
  "....................122...01222120...................",
  "..............00000000000001111112000................",
  "...........000101111121111111111111120000............",
  ".......00001111244444211111121111121111120000........",
  ".....001111211125a5a521122222444442112211111200......",
  "...001122222122222222222333345a5a5222222222211200....",
  ".00122223333333333333333444444444443333333222222100..",
  "0222333445555555555555555555555555555555554433332210.",
  ".23334555aa55555aa55555aa55555aa55555aa555554433320..",
  "..23444444444444444444444444444444444444444444432....",
  "....2333332222222222222222222222222222222333332......",
  ".......222445544333445555555555554433444455422.......",
  "..........433334443501111111111105344433334..........",
  "...........4aa4...45555555555555554...4aa4...........",
  "............bb.......0...0....0........bb............"
};
static const char *const pit[] = {
  ".....000000000.....",
  "...0023333333200...",
  ".0023444444433320..",
  "002344433333333320.",
  "0233333333332222100",
  ".11222222222221110.",
  "...1110000000011..."
};
static const char *const stones[] = {
  "..00.......00000....",
  ".0120....00112220...",
  "011230..0111222320..",
  "122334.012122233330.",
  "2333344122223333444.",
  "..333.42333344444..."
};

static void starscape(void) {
  static const uint8_t light[][2] = {
    {5,52},{12,42},{17,70},{24,35},{37,18},{40,59},{47,24},{58,69},{60,50},{68,30},
    {71,74},{77,17},{84,41},{91,59},{99,27},{109,72},{110,39},{118,18},{124,55},
    {133,25},{138,48},{145,66},{156,14},{169,59},{176,32},{185,74},{188,20},{185,52}
  };
  pk_clear(LCD5);
  for (int i = 0; i < (int)(sizeof light / sizeof *light); ++i) {
    int x = (light[i][0] + PK_W - view()/7) % PK_W, y = light[i][1];
    int t = (g.time / 13 + i*3) % 10;
    if (t < 2) sparkle(x,y,1,LCD2);
    else pk_dot(x, y, t < 5 ? LCD2 : LCD3);
  }
  int comet = (g.time + 146) % 398;
  if (comet < 72) {
    int x = 210-comet*3, y = 14+comet/2;
    pk_line(x,y,x+11,y-2,LCD3);
    pk_box(x,y,3,1,LCD0);
  }
  if (g.world == MOON) pk_art(PK_ART(earth), 140 - view()/8, 15, 0);
}

static const char *const dome[] = {
  "...................2...........",
  "...................3...........",
  "...................3...........",
  "..................333..........",
  "...........2333333333..........",
  ".........233334434443..........",
  ".......233343344434443.........",
  "......23344344333333333........",
  ".....2333333334443444433.......",
  "....233443444434443444433......",
  "....333333333333333333333......",
  "...34444444444444444444443.....",
  "...34224224224444444442243.....",
  "..3333333333333333333333333....",
  "..4444444444444444444444444...."
};
static const char *const dent[] = {
  "..00000...", ".0233330..", "023444320.", ".12222210.", "..100001.."
};

static void peaks(void) {
  static const uint8_t edge[] = {
    76,78,66,71,85,88,82,90,85,74,77,65,87,90,75,72,60,75,81,70,75,87,83,74,83,76,91,87,74,78,70
  };
  static const uint8_t front[] = {
    88,86,90,88,91,94,95,87,79,86,89,82,83,89,91,85,96,93,85,79,83,92,90,87,87
  };
  for (int x=0; x<PK_W; x+=2) {
    int u = x+view()/3, k = u/12;
    int top = edge[k]+(edge[k+1]-edge[k])*(u%12)/12;
    pk_box(x,top,2,PK_H-top,LCD4);
    if (edge[k]>edge[k+1]) {
      pk_box(x,top,2,3+(u%12)/2,LCD3);
      if (u%12<5) pk_box(x,top+5,2,3,LCD3);
    }
    u = x+view()/2; k = u/16;
    int ridge = front[k]+(front[k+1]-front[k])*(u%16)/16;
    pk_box(x,ridge,2,PK_H-ridge,LCD3);
    if (front[k]<front[k+1]) pk_box(x,ridge+1,2,(u%16)/2,LCD4);
  }
  int domeX = 145 - view()*2/3;
  pk_art(PK_ART(dome),domeX,75,0);
  pk_art(PK_ART(dome),domeX+247,73,0);
  pk_box(domeX+10,89,21,6,LCD3);
  if (g.time/19%5 == 0) pk_dot(domeX+19,75,LCD0);
}

static void terrain(void) {
  for (int x=0; x<PK_W; ++x) {
    int u = x+view(), y = ground(u), rim = 7+((u/5)%4);
    pk_box(x,y,1,128-y,LCD2);
    pk_box(x,y,1,2,LCD0);
    pk_box(x,y+2,1,rim-2,LCD1);
    pk_box(x,y+rim+7,1,17,LCD3);
    if ((u/3)%5 == 3) pk_box(x,y+rim+6,1,3,LCD2);
    if (u%19==6) pk_box(x,y+rim+1,3,1,LCD1);
    if (u%23==4) pk_box(x,y+4,3,1,LCD0);
  }
  static const int pits[] = {12,39,119,147,173,203,229,266,327,366,388,416,439,492,534};
  for (int j=0; j<(int)(sizeof pits/sizeof *pits); ++j) {
    int x = pits[j], u = x-view();
    if (u < -32 || u > PK_W+16) continue;
    if (j%3==1) pk_art(PK_ART(dent),u-5,ground(x)+4,0);
    else pk_art(PK_ART(pit),u-9,ground(x)+4+j%2*4,0);
    if (j%4==0 || j%4==3) pk_art(PK_ART(stones),u+7,ground(x+17)-4,0);
  }
}

// Ice cave. The dark hollows continue behind the ceiling and the nearer spires.
static const char *const shard[] = {
  "......w.......", ".....wba......", "....waba......", "...0aabna.....", "..0aaabbn.....",
  "..waabbnn.....", "..waabbnn.....", "..wabbbnn.....", "..wabbbnn.....", "..wabbbnn.a...",
  "..0abbbnnabb..", ".a0abbbnabbn..", ".baabbbnabbn..", ".banabbabbbn..", "..bnnnbbbnnn..",
  "..bbnbbbnnn...", "...nbbbnnn...."
};
static const char *const frost[] = {
  "000www0000000000", "0110000001100001", "2111001112111111",
  "3222111233212223", "4322223344222334", "4432233444323444",
  "4432344444434444", "4443444444444444"
};

static const char *const crevice[] = {
  "........3..........", ".......43....33....", ".....4453..334.....", "....445544344......",
  "...44555434........", "....445554.........", "......4554.........", ".......45..........",
  "........5.........."
};
static const char *const tooth[] = {
  "222112222", "322112334", "432123344", ".3212344.", ".4312344.",
  "..31234..", "..43234..", "...324...", "...43...."
};

static void cave(void) {
  pk_box(0,12,PK_W,PK_H,LCD4);
  for (int j = -1; j < 5; ++j) {
    int x = j*53 - (view()/4)%53, y = 34+(j%2)*8;
    pk_box(x+5,y+10,43,70,LCD5);
    pk_box(x+9,y+5,35,15,LCD5);
    pk_box(x+15,y,23,12,LCD5);
    pk_box(x+21,y-4,10,12,LCD5);
    pk_box(x+8,y+7,2,28,LCD3);
    pk_box(x+11,y+3,2,14,LCD3);
    pk_box(x+22,y-6,1,10,LCD3);
    pk_box(x+13,y+10,4,18,LCD4);
    pk_box(x+33,y-3,3,17,LCD4);
    for (int i=0; i<3; ++i) {
      int w = 5+i*3, u = x+12+i*13;
      int top = y+35+(j+i+2)%3*10;
      pk_tri(u-w,110,u-1,top,u+2,110,LCD3);
      pk_tri(u+2,110,u-1,top,u+w,110,LCD4);
    }
    if (g.time/30%3 == (j+1)%3) sparkle(x+23,y+19,1,LCD2);
    int dy = (g.time/2+43*(j+1)) % 99;
    if (dy < 65) pk_box(x+33,y+14+dy,1,2,AQUA);
  }
  for (int x = -view()%16; x < PK_W; x+=16) {
    int k = (x + view())/16, h = 10 + (k*11%8);
    pk_box(x,11,16,h-10,LCD3);
    pk_art(PK_ART(frost),x,h,PK_FLIP_Y);
    if (k%3==0) pk_art(PK_ART(tooth),x-1,h+5,0);
    if (k%5==0) pk_art(PK_ART(tooth),x+7,h+3,PK_FLIP_X);
  }
}

static void glacier(void) {
  for (int x = 0; x < PK_W; ++x) {
    int u = x + view(), y = ground(u);
    pk_box(x,y,1,128-y,LCD4);
    PkArt col = PK_ART(frost);
    for (int j = 0; j < col.h; ++j) {
      char tone = col.rows[j][u%16];
      pk_dot(x,y+j,tone == 'w' ? CREAM : tone-'0');
    }
    if (u%11 < 2) pk_box(x,y+9+u/11%4,1,3,LCD3);
  }
  for (int x = 7; x < WIDTH; x+=45) {
    int u = x-view();
    if (u < -24 || u > PK_W) continue;
    int y = ground(x+6);
    pk_art(PK_ART(crevice),u+16,ground(x+25)+5,0);
    pk_art(PK_ART(shard),u,y-12,0);
    if (x/45%2==0) pk_art(PK_ART(shard),u+9,y-7,PK_FLIP_X);
    if ((g.time/16+x)%8==0) sparkle(u+5,y-10,2,AQUA);
  }
}

static const char *const magma[] = {
  "...wyyyywwww....", "yyyyooyyyyoyyyww", "ooyooorooooyyoyy", "orrroorrrooroooo",
  "rdrrorrdrrroorrr", "ddrrrdddddrrrrrd", "dddrdddddddrdrdd", "dddddddddddddddd"
};
static const char *const island[] = {
  "...11111111.....", "..122222222111..", ".12233444443321.", "1223433334433321",
  "2233443334444432", "3334444344445443", "4344444445555544", "4445444455555554"
};
static const char *const vapor[] = {
  ".....33333........", "...333333333......", "..33333333333444..", "..333333333334444.",
  "444443333444444444", ".4444444444444444.", "....4444444444...."
};

static const char *const puff[] = {
  "....0000.....", "..00www10....", ".0www001100..", ".0ww00011110.", "0ww000001110.",
  "0w00000111210", ".000011112210", "..1111122220.", "...02222200..", ".....0000...."
};
static const char *const curl[] = {
  "..000..", ".0ww10.", "0ww1110", "0011220", ".11220.", "..000.."
};
static const char *const plume[] = {
  "........444444...........", "......44333333444........", "....44333333333344.......",
  "...443333333333334.......", "..4333333333333444444....", ".433333333334443333334...",
  "44333333444433333333334..", "433333443333333333333344.", "444444333333344443333334.",
  "...4433333334444444433444", "....444334444.....44444..", "......4444..............."
};
static const char *const basalt[] = {
  ".....33333333333......", "...33233333444443.....", "..3222333344444443....",
  ".322233334444444443...", "32223333344444444443..", "32333433344444444443..",
  "33334433344444443443..", "33444433344444333343..", "334444334444443334443.",
  "3444443344434433444443", "4444443333344434444443", "4444444333444444444443"
};

static void caldera(void) {
  for (int j=-1; j<4; ++j) {
    int x = j*104 + 25 - view()/4;
    int y = 65+(j%2)*12;
    pk_tri(x-63,111,x-6,y,x+9,111,LCD3);
    pk_tri(x+59,111,x-6,y,x+8,111,LCD4);
    pk_tri(x+59,111,x+7,y,x-6,y,LCD4);
    pk_tri(x+7,y,x+46,y+37,x+10,y+10,LCD3);
    pk_tri(x-33,y+18,x-8,y+5,x-15,y+20,LCD4);
    pk_box(x-6,y,15,2,ORANGE);
    for (int k=0; k<3; ++k) {
      int t = (g.time/6 + k*12) % 36;
      int u = x-5+t*2/3+(j%2?5:-5);
      if (t>7 && t<29) pk_art(PK_ART(plume),u-5,y-8-t,k%2);
      else pk_art(PK_ART(vapor),u,y-8-t,k%2);
    }
    for (int k=0; k<6; ++k) {
      int t = (g.time+11*(j+1)+k*7)%48;
      int u = x + (t*(k-3))/9;
      pk_dot(u,y-t*(48-t)/43-2,k%3?ORANGE:GOLD);
    }
    pk_line(x+5,y+2,x-3,y+9,ORANGE);
    pk_line(x-3,y+9,x+1,y+10,ORANGE);
    pk_line(x+1,y+10,x-5,y+16,ORANGE);
  }
  for (int j=-1; j<10; ++j) {
    int x = j*22 - view()/2%22, y = 81+(j+1)%3*7;
    pk_box(x,y+7,22,36,LCD4);
    pk_art(PK_ART(basalt),x,y,0);
    pk_box(x+4,y+11,2,16,LCD3);
    pk_box(x+10,y+8,3,15,LCD3);
  }
}

static void lake(void) {
  pk_box(0,112,PK_W,16,WINE);
  for (int x = -(view()+g.time/6)%16; x < PK_W; x+=16)
    pk_art(PK_ART(magma),x,110,0);
  for (int j = 0; j < 13; ++j) {
    int u = (j*37+g.time/8+PK_W*2-view())%PK_W;
    int y = 119 + (j*5)%9;
    pk_box(u,y,6,1,RED);
    pk_box(u+5,y-1,4,1,ORANGE);
    int t = (g.time + j*47)%89;
    if (t < 21) pk_box(u,109-t*(21-t)/12,2,2,t < 10 ? GOLD : ORANGE);
  }
  for (int i=0; i<STOPS; ++i) {
    int x = g.pad[i].x-view(), w = g.pad[i].half;
    for (int j=-w-4; j<w+1; j+=16) {
      pk_art(PK_ART(island),x+j,108,0);
      pk_art(PK_ART(island),x+j,115,PK_FLIP_X);
    }
  }
}

static const char *const deckTile[] = {
  "0111111011111112", "1222222122222223", "4555555555555555", "4211111111111135",
  "4122222222222235", "4123544444432235", "4123444444432235", "4122222222222235",
  "4233333333333335", "4555555555555555", "4333334333334335", "4555555555555555"
};
static const char *const array[] = {
  "222222222222222", "244424442444242", "244424442444242", "233323332333232",
  "244424442444242", "244424442444242", "222222222222222"
};

static const char *const globe[] = {
  "...........sssssssss...........",
  ".........sssssppppppps.........",
  ".......ssppppppppppppppp.......",
  ".....ssppppppppppppppppppp.....",
  "....ssppppppppppppppppppppp....",
  "...ssppppppppppppppppppppppp...",
  "...spppppppppppppppppppppppn...",
  "..spppppppppppppppppppppppnnn..",
  "..spppppppppppppppppppppnnnnn..",
  ".spppppppppppppppppppnnnnnnnnn.",
  ".spppppppppppppppppnnnnnnnnnnn.",
  "spppppppppppppppppnnnnnnnnnnnnn",
  "spppppppppppppppnnnnnnnnnnnnnnn",
  "sppppppppppppppnnnnnnnnnnnnnnnn",
  "spppppppppppppnnnnnnnnnnnnnnnnn",
  "ppppppppppppnnnnnnnnnnnnnnnnnnn",
  "pppppppppppnnnnnnnnnnnnnnnnnnnn",
  "ppppppppppnnnnnnnnnnnnnnnnnnnnn",
  "ppppppppnnnnnnnnnnnnnnnnnnnnnnn",
  "pppppppnnnnnnnnnnnnnnnnnnnnnnnn",
  ".pppppnnnnnnnnnnnnnnnnnnnnnnnn.",
  ".ppppnnnnnnnnnnnnnnnnnnnnnnnnn.",
  "..pppnnnnnnnnnnnnnnnnnnnnnnnn..",
  "..ppnnnnnnnnnnnnnnnnnnnnnnnnn..",
  "...nnnnnnnnnnnnnnnnnnnnnnnnn...",
  "....nnnnnnnnnnnnnnnnnnnnnnn....",
  ".....nnnnnnnnnnnnnnnnnnnnn.....",
  ".......nnnnnnnnnnnnnnnnn.......",
  ".........nnnnnnnnnnnnn.........",
  "...........nnnnnnnnn..........."
};
static const char *const hatch[] = {
  "0000000000000001", "0111111111111112", "1222222222222223", "2355555555555534",
  "3501111011111255", "3513333233333355", "3514444344444355", "3514444344444355",
  "3513333233333355", "3522222322222355", "4355555555555535", "5555555555555555"
};

static void orbit(void) {
  int x = 149 - view()/8;
  for (int k=0; k<3; ++k) pk_line(x-33,41+k,x+33,27+k,LCD3);
  pk_art(PK_ART(globe),x-15,20,0);
  pk_line(x-12,26,x+6,22,SKIN);
  pk_line(x-12,27,x+6,23,SKIN);
  pk_line(x-15,34,x+10,28,SKIN);
  pk_line(x-15,35,x+8,30,SKIN);
  pk_line(x-14,40,x-4,38,SKIN);
  pk_line(x-33,42,x-28,45,LCD1); pk_line(x+33,28,x+31,32,LCD1);
  for (int k=0; k<3; ++k) pk_line(x-28,44+k,x+31,30+k,k==0?LCD0:LCD2);
  for (int j=-2; j<7; ++j) {
    int u = j*44 - view()/3%44;
    int y = 72 + (j+2)*17%26;
    pk_box(u, y, 25,56,LCD4);
    pk_box(u+3,y-4,18,9,LCD4);
    pk_box(u+7,y-13,2,11,LCD4);
    if (j%2) {
      pk_box(u+11,y-16,2,15,LCD3);
      pk_art(PK_ART(array),u-6,y-14,0);
      pk_art(PK_ART(array),u+15,y-14,0);
      pk_box(u+9,y-12,6,3,LCD3);
    } else pk_dot(u+7,y-14,g.time/24%2 ? LCD1 : LCD3);
    for (int i=0; i<4; ++i) {
      pk_box(u+5,y+4+i*5,14,2,LCD5);
      pk_box(u+6+i*3,y+4+i*5,2,1,LCD2);
    }
    pk_box(u+25, y+10, 19,34,LCD4);
    pk_box(u+27, y+14, 16,3,LCD3);
  }
}

static void hangar(void) {
  for (int u = -view()%16; u < PK_W; u+=16) {
    int y = ground(u+view());
    pk_box(u,y,16,PK_H-y,LCD4);
    pk_art((u+view())%48==0?PK_ART(deckTile):PK_ART(hatch),u,y,0);
    for (int i=0; i<3; ++i) pk_box(u+2,y+13+i*4,12,2,LCD5);
    if ((u+view())%48==0) {
      pk_box(u+5,y+4,6,3,LCD5);
      pk_box(u+6,y+5,4,1,AQUA);
    }
  }
}

static const char *const drone[] = {
  ".....0000000.....", "....0wrrrrrd0....", "...0wrrrddddd0...", "..0rr5555555dd0..",
  ".0rr5wy555yw5dd0.", ".0rd55y555y55dd0.", "0wwd555555555d110", "0w12ddddddddd2210",
  ".05555ddddd55550.", "..0505555555050..", "...00..555..00..."
};
static const char *const icePick[] = {
  ".0aa0bb0.", "0waaaabb0", "0waabbnb0", "0waabnbb0", "0waabnbb0", "0waabbnb0", ".0waabb0.",
  "0wrrrddd0", "0rrrrrdd0", ".0rddd50.", "..0abn0..", "..0abn0..", "...0ro...", "...0ro...", "....o...."
};
static const char *const clinker[] = {
  ".....oooooo......", "...ooyyoorrro....", "..oywyo443ddro...", ".oyo43223334dro..", ".o433324533344ro.",
  "oo423445554334ro.", "o4334455d554344ro", "o344455dro55544ro", "or4445droo5545dro", ".or4555rd5545dro.",
  ".or5544555544dro.", "..or55544555dro..", "...ord55555dro...", "....oorrddroo....", "......oooo......."
};
static const char *const bearing[] = {
  "...00000...", "..0111220..", ".012555520.", "01250112520", "01251222520", "01252223520",
  "02253333530", "02335555330", ".033333330.", "..0333330..", "...00000..."
};
static const char *const weight[] = {
  "..00000..", ".0wrrrd0.", "0wrrrrrd0", "0rr555rd0", "0rr5y5dd0",
  "0rr555dd0", "0drddddd0", ".0ddddd0.", "..00000.."
};

static void machinery(void) {
  for (int i = g.trip ? 0 : 1; i < STOPS; ++i) {
    Hazard a = g.hazard[i];
    Motion h = obstacle(i);
    int x = pk_round(h.x)-view(), y = pk_round(h.y), t = h.phase;
    if (x < -42 || x > PK_W+90) continue;
    if (g.world == MOON) {
      int wing = (t/7)%2, fire = (t/4)%3;
      for (int j = -1; j <= 1; j+=2) {
        pk_box(x+9*j-1,y-1-wing,3,5,LCD0);
        pk_box(x+9*j-1,y-wing,3,3,RED);
        pk_box(x+9*j-3,y-2-wing,7,1,LCD2);
      }
      pk_art(PK_ART(drone),x-8,y-6,0);
      pk_box(x-1,y+4,3,2+fire,ORANGE);
      pk_dot(x,y+5,CREAM);
    } else if (g.world == ICE) {
      if (y >= ground(a.x)-4) continue;
      int shake = t>=136 && t<198 ? t/3%3-1 : 0;
      outlined(PK_ART(icePick),x-4+shake,y-7,0);
      if (t>=136 && t<198) {
        pk_box(x-4,40,9,11,LCD5);
        pk_sign(x-2,42,'!',t/9%2 ? GOLD : RED);
        pk_dot(x-2,51+t%28,AQUA);
        pk_box(x+2,50+(t+8)%29,1,2,CREAM);
      } else if (t<136) pk_box(x,y+8+t%43,1,2,AQUA);
    } else if (g.world == LAVA) {
      int u = a.vent - view(), z = steam(i);
      pk_art(PK_ART(island),u-8,105,0);
      pk_box(u-5,105,10,4,LCD5);
      pk_box(u-4,106,8,1,GOLD);
      for (int k=0; k<7; ++k) {
        int rise = (t+10*k)%70;
        if (rise>z+5) continue;
        int v = u + pk_round((2+rise/14)*pk_sin(2.4f*k+t*.05f));
        if (rise>17 && rise<z-9) pk_art(PK_ART(puff),v-6,101-rise,k%2);
        else pk_art(PK_ART(curl),v-3,102-rise,k%2);
      }
      if (z>25) {
        int top = 97-(t%20);
        pk_line(u-3,top+3,u,top,CREAM);
        pk_line(u+3,top+3,u,top,CREAM);
      }
      outlined(PK_ART(clinker),x-8,y-7,0);
      for (int k=0; k<4; ++k) {
        int n = (t/2+4*k)%16;
        pk_dot(x-6+4*k,y-n-5, k%2 ? RED : ORANGE);
      }
    } else {
      int u = pk_round(h.u)-view(), v = pk_round(h.v);
      for (int j=0; j<3; ++j) pk_art(PK_ART(deckTile),x-8,y+12*j,0);
      for (int j=0; j<=16; ++j) {
        int q = x+(u-x)*j/16, b = y+(v-y)*j/16;
        pk_disc(q,b,3,LCD0);
      }
      for (int j=0; j<=16; ++j) {
        int q = x+(u-x)*j/16, b = y+(v-y)*j/16;
        pk_disc(q,b,2,j%4<2?RED:LCD5);
      }
      pk_art(PK_ART(bearing),x-5,y-5,0);
      outlined(PK_ART(weight),u-4,v-4,0);
      if (t/9%2) sparkle(u,v,1,GOLD);
    }
  }
}

static const char *const chevron[] = {
  "000.......000", "0wy00...00yw0", ".0wyy000yyw0.", "..0wyyyyyw0..",
  "....0wyw0....", ".....0w0.....", "......0......"
};
static const char *const pointer[] = {
  ".....00....",".....0y0...",".....0wy0..","000000wwy0.","0wyyyyyyyy0",
  "0oyyyyyyyy0","000000yyo0.",".....0yo0..",".....0o0...", ".....00...."
};
static const char *const porter[] = {
  "..55555..", ".5wwww05.", "5ww555555", "5w5aabnn5", "505bnnnn5", ".5155555.",
  "5b5yyy5..", "5n5w01w5.", ".55bbb55."
};
static const char *const crate[] = {
  "55555555","5wyyyyk5","5ykkkok5","5ykkook5","5ykookk5","5yokkkk5","5oooooo5","55555555"
};

static const char *const column[] = {
  "555555555", "510111125", "502222335", "512554325", "512444325", "512554325",
  "512444325", "512554325", "512444325", "512222325", "523333345", "555555555"
};
static const char *const beacon[] = {
  "..000..", ".0wyyo.", ".0yyo5.", ".05550.", "..010..", "..020.."
};

// The cargo lift comes down while the porter runs out to meet it.
static void delivery(int x, int y, int w) {
  int t = SERVICE-g.dock;
  int span = (int)pk_minf(w-5,pk_minf(t,g.dock));
  pk_box(x-span,y+9,span*2+1,17,LCD5);
  pk_box(x-span,y+24,span*2+1,2,LCD2);
  int open = (int)pk_minf(5,pk_minf(t,g.dock)/2);
  pk_box(x-open,y+3,2*open+1,9,LCD5);
  if (t<9 || g.dock<10) return;
  int walk = (int)pk_clamp(t-10,0,30);
  int out = (int)pk_clamp(t-45,0,36);
  int dx = (w-13)*(30-walk)/30;
  int u = x + 8 + dx - (w-5)*out/36;
  int stride = (t/5)%2, hop = t>35 && t<45 ? 1 : 0;
  int lift = t < 30 ? (t-9)*10/21 : 10;
  if (t<44) {
    pk_box(x-5,y+6,11,lift+1,LCD3);
    pk_box(x-4,y+6,9,lift+1,LCD4);
  }
  pk_art(PK_ART(porter),u-4,y+13-stride+hop,PK_FLIP_X);
  pk_box(u-2-stride,y+22-stride+hop,2,2+stride-hop,LCD0);
  pk_box(u+1+stride,y+22+hop,2,2-hop,LCD1);
  pk_art(PK_ART(crate),t<44?x-4:u-11,y+6+lift-(t<44?0:stride),0);
}

static void station(int i) {
  Pad d = g.pad[i];
  int x = d.x-view(), y = d.y, w = d.half;
  if (x < -w-4 || x > PK_W+w+4) return;
  int active = g.stop == i && !g.transfer, shine = g.time/10%3;
  int color = active ? LEAF : LCD2;
  pk_box(x-w+2,y+4,w*2-3,24,LCD5);
  pk_box(x-w+3,y+6,w*2-5,20,LCD4);
  pk_box(x-w+3,y+25,w*2-5,2,LCD2);
  pk_box(x-9,y+9,19,16,LCD5);
  pk_box(x-8,y+10,17,15,LCD3);
  for (int j=-1; j<=1; j+=2) {
    pk_box(x+(j<0?-8:1),y+10,8,14,LCD2);
    pk_box(x+(j<0?-8:1),y+10,8,1,LCD1);
    pk_box(x+(j<0?-7:2),y+12,6,5,LCD4);
    pk_box(x+(j<0?-6:3),y+13,4,2,active?AQUA:LCD3);
    pk_box(x+(j<0?-6:3),y+21,4,1,LCD3);
    int u = x + j*(w-4);
    pk_art(PK_ART(column),u-4,y+9,0);
    pk_box(u-5,y+20,11,6,LCD5);
    pk_box(u-4,y+21,9,3,LCD3);
    pk_box(u-4,y+21,9,1,LCD1);
    pk_box(u-6,y+25,13,3,LCD4);
    pk_box(u-5,y+25,11,1,LCD2);
    pk_art(PK_ART(beacon),u+4*j-3,y-6,active?0:PK_FLASH(LCD2));
    if (active && shine == 0) sparkle(u+4*j,y-5,2,GOLD);
  }
  pk_box(x-w-2,y,2*w+5,8,LCD5);
  pk_box(x-w-1,y,2*w+3,2,active ? CREAM : LCD1);
  pk_box(x-w,y+1,2*w+1,2,color);
  if (active && !g.dock) {
    int u = w-2-(g.time/3)%(w-2);
    pk_box(x-u-1,y+1,3,1,LCD0);
    pk_box(x+u-1,y+1,3,1,LCD0);
  }
  for (int k=-w+2; k<w-1; k+=6) {
    pk_line(x+k,y+6,x+k+2,y+4,active ? GOLD : LCD3);
    pk_line(x+k+1,y+6,x+k+3,y+4,active ? ORANGE : LCD3);
  }
  for (int k=-1; k<=1; ++k) pk_box(x+5*k-1,y+8,3,1,k+1==shine ? AQUA : LCD2);
  if (active && !g.dock && (pk_absf(g.x-d.x)>22 || g.y<y-49))
    outlined(PK_ART(chevron),x-6,y-18+pk_round(2*pk_sin(g.time*.12f)),0);
  if (active && g.dock) delivery(x,y,w);
}

static void guidance(void) {
  int i = g.stop + (g.dock > 0);
  if (i == STOPS) {
    if (g.dock < SERVICE-52) pk_art(PK_ART(chevron),pk_round(g.x)-view()-6,13+g.time/10%2,PK_FLIP_Y);
    return;
  }
  int x = g.pad[i].x - view();
  if (x < 8 || x > PK_W-8 || (g.dock && g.dock < SERVICE-20)) {
    int wave = g.time/12%3;
    outlined(PK_ART(pointer), x < 8 ? 3+wave : 178-wave, 77, x < 8 ? PK_FLIP_X : 0);
  }
}

static void scores(void) {
  if (g.dock) {
    int x = pk_round(g.x) - view(), y = pk_round(g.y)-26;
    for (int i=0; i<3; ++i) {
      int u = x-19+i*14, v = y-3+(i==1?-4:0);
      if (i < g.stars && SERVICE - g.dock > i * 7) pk_art(PK_ART(star),u,v,0);
      else pk_art(PK_ART(star),u,v,PK_FLASH(LCD3));
    }
  }
  for (int i = 0; i < 5; ++i) {
    Score a = g.points[i];
    if (!a.life) continue;
    int x = (int)pk_clamp(a.x-view(),16,175);
    int y = (int)pk_maxf(13,a.y-(49-a.life)/3);
    if (a.value < 0) {
      pk_sign(x-9,y+1,'-',LCD5);
      pk_num(x-4,y+1,1,LCD5);
      pk_sign(x-9,y,'-',CREAM);
      pk_num(x-4,y,1,CREAM);
      pk_heart(x+3,y,1);
      continue;
    }
    if (g.dock) y -= 5;
    else if (pk_absf(x-(g.x-view())) < 25 && pk_absf(y-g.y)<23) {
      y = pk_round(g.y)-25;
      if (y < 13) {
        x = pk_round(g.x)-view()+(g.x-view()<38?29:-29);
        y = 14;
      }
    }
    for (int j = -1; j<=1; ++j) for (int k = -1; k<=1; ++k)
      if (j || k) pk_num_big(x+j,y+k,a.value,LCD5,1);
    pk_num_big(x,y,a.value,GOLD,1);
  }
}

static void gauges(void) {
  pk_hud(g.hull, 3, -1);
  int c = g.fuel > 20 ? BLUE : RED;
  pk_frame(33,2,7,7,LCD5);
  pk_box(34,3,5,5,c);
  pk_box(35,1,3,2,LCD5);
  pk_box(35,4,2,2,CREAM);
  pk_box(42,2,42,7,LCD5);
  int n = pk_round(g.fuel * .4f);
  pk_box(43,3,n,5,c);
  pk_box(43,3,n,1,g.fuel > 20 ? AQUA : GOLD);
  for (int j = 1; j < 8; ++j) pk_box(42+j*5,3,1,5,LCD5);
  float risk = g.loose > 23 ? 2 : stress();
  static const char *const dial[] = {
    ".....5555555.....",
    "...55ggg5rrr55...",
    "..5ggggg5rrrrr5..",
    ".5gggggg5rrrrrr5.",
    ".5gggggg5rrrrrr5.",
    "5ggggggg5rrrrrrr5",
    "5gggggg555rrrrrr5",
    "55555555555555555"
  };
  pk_art(PK_ART(dial),92,1,0);
  float angle = pk_clamp(risk - 1, -1, 1) * 1.4f;
  pk_line(100,7,100+pk_round(6*pk_sin(angle)),7-pk_round(6*pk_cos(angle)),CREAM);
  pk_box(99,7,3,2,LCD5);
  if (g.warning && !g.dock && !g.wreck) pk_box(99,7,3,2,risk>1?RED:GOLD);
  for (int j = 0; j < STOPS; ++j) {
    pk_box(117+7*j,3,5,5,LCD5);
    pk_box(118+7*j,4,3,3,j < g.stop + (g.dock>0 || g.transfer>0) ? GOLD : j == g.stop ? LEAF : LCD2);
  }
  if (g.chain > 1) { pk_sign(143,2,'x',LCD5); pk_num(149,2,g.chain,LCD5); }
}

static void draw(void) {
  starscape();
  if (g.world == MOON) { peaks(); terrain(); }
  if (g.world == ICE) { cave(); glacier(); }
  if (g.world == LAVA) { caldera(); lake(); }
  if (g.world == PORT) { orbit(); hangar(); }
  int x = 18 - view() / 2 - g.tick / 5;
  if (x > -28) pk_art(PK_ART(carrier), x-26, 12+pk_round(2*pk_sin(g.time*.04f)), 0);
  machinery();
  for (int i = 0; i < STOPS; ++i) station(i);
  pickups();
  pk_bits_draw(view(), 0);
  if (g.wreck) explosion();
  else ship();
  if (!g.transfer) guidance();
  scores();
  gauges();
}

const PkGame pk_moon_lander = {
  "moon-lander", "MOON LANDER", "Tilt to steer, lever for power. Land softly.", PK_FLIGHT,
  .start = start, .step = step, .draw = draw, .bot = bot
};
