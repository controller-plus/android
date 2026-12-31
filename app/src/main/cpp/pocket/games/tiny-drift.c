// TINY DRIFT. A lap is measured along the centre stripe. The tyres travel
// a shorter distance on the inside, even when the body is pointing sideways.
#include "../pocket.h"

enum { SECTIONS = 288, MARKS = 2200, BOLTS = 8 };
static const float quarter = 1.57079633f;

typedef struct { float x, y, nx, ny; } Road;  // right normal, in the driver's frame
typedef struct {
  float s, side, speed, line, skid, shift;
  int mistake, next, paid, draft, boost, rub;
} Rival;
typedef struct { int16_t x[2], y[2]; uint8_t join; } Mark;
typedef struct { int value, life, x, y, color; } Prize;
typedef struct {
  Road path[SECTIONS + 1];
  float length, unit, pace;
  int table, lap, clock, tick, place, finish, clear;
  float s, side, speed, wheel, yaw, slip, x, y, angle, cx, cy;
  int drift, boost, charge, holdX, holdA, stop, safe, bump, chain, grace, skim;
  int marked, nmarks, taken, lapSign;
  Rival other[3];
  Mark marks[MARKS];
  Prize prize[2];
} Race;
static Race g;

// Straight lengths alternating with signed quarter-circle radii. Right turns
// are positive. Each loop meets the grid heading east again.
static const int16_t tracks[3][17] = {
  {118,94, 196,112, 77,83, 19,-84, 154,92, 36,88, 302},
  {138,78, 32,-86, 20,72, 44,100, 379,145, 181,86, 144},
  {166,72, 70,78, 98,-82, 37,74, 219,95, 68,66, 52,-68, 51,65, 157}
};

static Road along(Road r, float dist, float radius) {
  if (!radius) {
    r.x += dist * r.ny;
    r.y -= dist * r.nx;
  } else {
    float a = dist / radius, c = pk_cos(a), s = pk_sin(a);
    float nx = c*r.nx - s*r.ny, ny = c*r.ny + s*r.nx;
    r.x += radius * (r.nx - nx);
    r.y += radius * (r.ny - ny);
    r.nx = nx; r.ny = ny;
  }
  return r;
}

static void build_track(void) {
  const int16_t *pieces = tracks[g.table];
  int n = g.table == 2 ? 17 : 13;
  for (int i = 0; i < n; i++)
    g.length += (i & 1) ? quarter * pk_absf(pieces[i]) : pieces[i];
  g.unit = g.length / SECTIONS;
  Road r = {0,0,0,1};
  float start = 0;
  int j = 0;
  for (int i = 0; i < n; i++) {
    float radius = (i & 1) ? pieces[i] : 0;
    float len = radius ? quarter * pk_absf(radius) : pieces[i];
    while (j < SECTIONS && j*g.unit < start + len) {
      g.path[j] = along(r, j*g.unit - start, radius);
      j++;
    }
    r = along(r, len, radius);
    start += len;
  }
  g.path[SECTIONS] = g.path[0];
}

static Road road(float s) {
  float u = s / g.unit;
  u -= SECTIONS * pk_floor(u / SECTIONS);
  int i = (int)u;
  if (i >= SECTIONS) return g.path[0];
  Road a = g.path[i], b = g.path[i+1];
  u -= i;
  return (Road){pk_mix(a.x,b.x,u), pk_mix(a.y,b.y,u),
                pk_mix(a.nx,b.nx,u), pk_mix(a.ny,b.ny,u)};
}

static float turn(float s) {
  Road a = road(s - 10), b = road(s + 10);
  return (a.nx*b.ny - a.ny*b.nx) * .05f;
}

static void grid(int table) {
  g = (Race){0};
  pk_bits_clear();
  g.table = table;
  build_track();
  g.pace = g.length / (1470 - 65*table);
  g.s = g.x = -90;
  g.side = g.y = 12;
  g.cx = -49; g.cy = -14;
  g.charge = 45;
  g.clock = 36 * PK_FPS;
  g.place = 4;
  for (int i = 0; i < 3; i++) {
    Rival *r = &g.other[i];
    r->s = -68 + i * 25;
    r->side = i == 1 ? 12 : -12;
    r->line = r->side;
    r->next = pk_range(130,350);
  }
}

static void start(void) { grid(0); }

static int mid_y(void) { return pk.demo ? 53 : 70; }

static void award(int points, int slot, int color) {
  pk_add(points);
  // Leave the score behind the car a moment, even as the camera turns a corner.
  int x = 96 + pk_round(g.x-g.cx) + (slot ? 14 : -36);
  int y = mid_y() + pk_round(g.y-g.cy);
  y += y < 43 ? 17 : -16;
  x = (int)pk_clamp(x,2,points >= 1000 ? 160 : 166);
  g.prize[slot] = (Prize){points,36,x,y,color};
}

static void fuel(int amount) {
  if (g.charge < 100 && g.charge + amount >= 100) {
    pk_sound(S_POWER);
    pk_buzz(PK_MEDIUM);
    pk_burst(g.x,g.y,9,1.2f,CREAM,GOLD);
  }
  g.charge += amount;
  if (g.charge > 100) g.charge = 100;
}

static void scrape(void) {
  g.speed *= .54f;
  if (pk.score) award(-(int)pk_minf(10,pk.score),1,RED);
  g.yaw = g.side < 0 ? .23f : -.23f;
  g.slip *= -.45f;
  g.stop = 3; g.safe = 120; g.bump = 18;
  g.chain = g.boost = g.grace = g.drift = g.skim = 0;
  g.marked = 0;
  pk_burst(g.x,g.y,18,1.65f,ORANGE,CREAM);
  pk_sound(S_HIT); pk_buzz(PK_HEAVY);
}

static void rubber(void) {
  if (g.nmarks == MARKS) return;
  float c = pk_cos(g.angle), s = pk_sin(g.angle);
  Mark m = {0};
  for (int j = 0; j < 2; j++) {
    int w = j ? 6 : -6;
    m.x[j] = (int16_t)pk_round(g.x - 8*c - w*s);
    m.y[j] = (int16_t)pk_round(g.y - 8*s + w*c);
  }
  if (g.marked) {
    Mark *prev = &g.marks[g.nmarks-1];
    int dx = prev->x[0] - m.x[0], dy = prev->y[0] - m.y[0];
    if (dx*dx + dy*dy < 16) return;
    m.join = 1;
  }
  g.marks[g.nmarks++] = m;
  g.marked = 1;
}

static void skid(void) {
  if (g.drift && pk_absf(g.slip) > .14f && !g.bump) {
    rubber();
    if (g.tick % 4 == 0) pk_puff(g.x - 9*pk_cos(g.angle),g.y - 9*pk_sin(g.angle),2,LCD0);
    int carving = turn(g.s)*g.wheel > .0012f;
    if (carving && pk_absf(g.side) < 27 && g.speed > g.pace*.64f) {
      g.grace = 10;
      if (!g.chain) { pk_sound(S_WHOOSH); pk_buzz(PK_LIGHT); }
      g.chain++;
      if (g.chain % 18 == 0) {
        int combo = (int)pk_minf(5,g.chain/18);
        award(5*combo*(g.lap == 2 ? 2 : 1),0,combo >= 3 ? GOLD : CREAM);
        fuel(13 + combo*2);
        pk_burst(g.x,g.y,4,.95f,GOLD,LCD0);
        pk_sound(combo >= 3 ? S_COIN : S_MOVE); pk_buzz(PK_LIGHT);
      }
    }
  } else g.marked = 0;
  if (g.grace && !--g.grace) g.chain = 0;
  // A clean exit from the very edge pays once per excursion.
  if (pk_absf(g.side) >= 23 && !g.safe && g.chain) g.skim = 1;
  if (g.skim && pk_absf(g.side) < 18) {
    if (!g.safe) {
      award(35,1,GOLD); fuel(15);
      pk_burst(g.x,g.y,8,1.4f,GOLD,CREAM);
      pk_sound(S_GEM); pk_buzz(PK_MEDIUM);
    }
    g.skim = 0;
  }
}

static void drive(const PkPad *p) {
  float steer = pk_clamp((pk_absf(p->steer) - .055f) / .625f,0,1);
  g.wheel = pk_mix(g.wheel,p->steer < 0 ? -steer : steer,.24f);
  if (g.boost) g.boost--;
  if (g.safe) g.safe--;
  if (g.bump) g.bump--;
  if (g.holdA && !g.boost && !g.bump && g.charge >= 100) {
    g.charge = g.holdA = 0;
    g.boost = 66;
    pk_burst(g.x,g.y,12,1.8f,GOLD,CREAM);
    pk_sound(S_WHOOSH); pk_buzz(PK_MEDIUM);
  }
  float gas = pk_clamp(p->gas/.68f,0,1), brake = pk_clamp(p->brake/.65f,0,1);
  float bend = turn(g.s);
  g.drift = g.holdX && !g.bump && g.speed > .45f && pk_absf(g.wheel) > .10f;
  // Grinding along the kerb must cost more than cutting the corner saves.
  float grip = 1 - .055f*pk_maxf(0,pk_absf(g.side)-22);
  // With the tail out, carrying the slide past the exit scrubs off speed.
  if (g.drift) grip *= bend*g.wheel > .0012f ? .95f : .77f;
  float top = g.pace * (g.boost ? 1.44f : gas) * (1-brake)*grip;
  float accel = g.speed < top ? (g.boost ? .087f : .037f) : .019f + brake*.067f;
  g.speed = pk_toward(g.speed,top,accel);
  // Yaw is the direction of travel relative to the tangent. Some of the
  // curve is followed for free. The rest needs the wheel or a slower line.
  float edge = pk_maxf(0,pk_absf(g.side)-19);
  float spring = .00043f + edge*.000031f;
  float k = g.wheel * (g.drift ? .026f : .024f) - bend*(.68f + g.table*.055f);
  g.yaw += g.speed * (k - g.side*spring - g.yaw*.040f);
  g.yaw = pk_clamp(g.yaw,-.74f,.74f);
  float slip = g.wheel * (g.drift ? .93f : .115f);
  g.slip = pk_mix(g.slip,slip,g.drift ? .115f : .18f);
  g.side += g.speed * pk_sin(g.yaw);
  g.s += g.speed * pk_cos(g.yaw) / (1 - bend*g.side);
  if (pk_absf(g.side) > 30) {
    g.side = g.side > 0 ? 30 : -30;
    if (!g.safe) scrape();
    else g.yaw = g.side > 0 ? -.13f : .13f;
  }
  Road r = road(g.s), ahead = road(g.s+49);
  g.x = r.x + r.nx*g.side;
  g.y = r.y + r.ny*g.side;
  g.angle = pk_atan2(-r.nx,r.ny) + g.yaw + g.slip;
  float look = pk.demo ? .43f : .64f;
  g.cx = pk_mix(g.cx,ahead.x + r.nx*(10 + g.side*.55f),.113f);
  float offset = pk_clamp(-g.s*.27f,0,14);
  g.cy = pk_mix(g.cy,pk_mix(r.y,ahead.y,look) + r.ny*g.side*.55f-offset,.113f);
  skid();
}

// Only the physical gap wraps. The standings always count whole laps.
static float gap_to(float distance) {
  return distance - g.length*pk_round(distance/g.length);
}

// Rounded bumpers are smaller than the toys. Let the player squeeze past
// without taking damage. At the barrier a rival has to yield lengthwise.
static void separate(Rival *r, float s, float side, int player) {
  float d = gap_to(r->s-s);
  if (pk_absf(d) > 43 || pk_absf(r->side-side) >= 17) return;
  float scale = 1 - turn(s)*(r->side+side)*.5f;
  float x = d * scale / 23, y = (r->side-side)/17;
  float dist = x*x+y*y;
  if (dist >= 1) return;
  float inv = 1 / pk_sqrt(pk_maxf(.0001f,dist));
  float target = pk_clamp(side + 17*y*inv,-26,26);
  float z = (target-side)/17;
  float wide = 23*pk_sqrt(1-z*z)/scale;
  r->s += (d < 0 ? -wide : wide) - d;
  r->side = target;
  if (player) {
    if (!r->rub && !g.safe && g.speed > .5f) {
      pk_puff(g.x,g.y,4,LCD0);
      pk_sound(S_BOUNCE); pk_buzz(PK_LIGHT);
    }
    r->rub = 28;
  }
}

static void rivals(float old_s) {
  float previous[3];
  g.place = 1;
  for (int i = 0; i < 3; i++) {
    Rival *r = &g.other[i];
    previous[i] = r->s;
    if (r->rub) r->rub--;
    float gap = r->s - g.s, curve = turn(r->s+20);
    if (--r->next == 0) {
      r->mistake = pk_range(37,64);
      r->next = pk_range(320,560);
      r->line = (float)pk_range(-14,14);
    }
    if (r->mistake) r->mistake--;
    float line = r->line + curve*350 + 4*pk_sin(.014f*g.tick + 2*i);
    if (r->mistake) line = curve > 0 ? -23 : 23;
    float v = .950f + .026f*i + .012f*g.lap + .016f*g.table;
    // The trailing toys can build a charge in the wake of the pack.
    if (r->boost) r->boost--;
    else if (gap < -16 && gap > -205 && !r->mistake) {
      r->draft += gap < -64 ? 2 : 1;
      if (r->draft >= 76) {
        r->boost = 48;
        r->draft = 0;
      }
    }
    if (r->boost) v += .34f;
    if (r->mistake) v *= .73f;

    // Pull out early to pass. If two toys want the same opening, the one
    // behind lifts off. The player always has priority in a squeeze.
    float d = gap_to(gap);
    if (d > -66 && d < 51) {
      if (g.side > 4 || (g.side >= -4 && r->side < g.side)) line = pk_minf(line,g.side-21);
      else line = pk_maxf(line,g.side+21);
      if (d < 0 && d > -31 && pk_absf(g.side-r->side) < 16) v *= .71f;
    }
    for (int j = 0; j < 3; j++) if (i != j) {
      Rival *q = &g.other[j];
      float ahead = gap_to(q->s-r->s);
      if (ahead <= 0 || ahead > 54) continue;
      if (pk_absf(q->side-line) < 19) {
        float pass = q->side + (q->side > 0 ? -21 : 21);
        if (pk_absf(d) > 48 || pk_absf(g.side-pass) >= 19) line = pass;
      }
      if (ahead < 32 && pk_absf(q->side-r->side) < 17) v *= .77f;
    }
    float lane = pk_clamp(line,-23,23);
    r->shift = pk_mix(r->shift,pk_clamp((lane-r->side)*.09f,-.54f,.54f),.18f);
    r->side += r->shift;
    r->speed = pk_toward(r->speed,v*g.pace,.027f+.004f*i);
    float yaw = r->shift*.65f + curve*8;
    r->skid = pk_mix(r->skid,r->mistake ? -.32f : yaw,.13f);
    r->s += r->speed / (1 - turn(r->s)*r->side);
  }
  // Give the player the final say when three cars meet abreast.
  for (int i = 0; i < 3; i++) {
    Rival *r = &g.other[i];
    for (int pass = 0; pass < 2; pass++) {
      for (int j = 0; j < i; j++) separate(r,g.other[j].s,g.other[j].side,0);
      separate(r,g.s,g.side,1);
    }
    if (r->s > g.s) g.place++;
    else if (previous[i] > old_s && r->paid <= g.lap) {
      int close = !r->rub && pk_absf(g.side-r->side) < 25;
      award(close ? 60 : 25,1,GOLD);
      if (close) fuel(14);
      pk_burst(g.x,g.y,8,1.1f,CREAM,GOLD);
      pk_sound(S_GEM); pk_buzz(PK_MEDIUM);
      r->paid = g.lap+1;
    }
  }
}

static float bolt_s(int i) { return (i+.55f) * g.length / BOLTS; }
static int bolt_side(int i) { return ((i+g.lap)&1) ? -16 : 16; }

static void step(const PkPad *p) {
  if ((p->keys|p->pressed) & PK_X) g.holdX = 6;
  else if (g.holdX) g.holdX--;
  if ((p->keys|p->pressed) & PK_A) g.holdA = 6;
  else if (g.holdA) g.holdA--;
  if (g.stop) { g.stop--; return; }
  pk_bits_step();
  g.tick++;
  for (int i = 0; i < 2; i++) if (g.prize[i].life) g.prize[i].life--;
  if (g.lapSign) g.lapSign--;
  if (g.finish) {
    if (g.clear && g.finish % 16 == 0)
      pk_burst(g.x+pk_range(-30,30),g.y-12,10,1.8f,GOLD,CREAM);
    if (!--g.finish) {
      if (g.clear && g.table < 2) grid(g.table+1);
      else pk_over();
    }
    return;
  }
  float old_s = g.s;
  drive(p);
  rivals(old_s);
  if (g.lap) for (int i = 0; i < BOLTS; i++) {
    if (g.taken & (1 << i)) continue;
    if (pk_absf(g.s - g.lap*g.length - bolt_s(i)) < 16 && pk_absf(g.side - bolt_side(i)) < 16) {
      g.taken |= 1 << i;
      award(30,1,GOLD); fuel(32);
      pk_burst(g.x,g.y,13,1.6f,GOLD,CREAM);
      pk_sound(S_COIN); pk_buzz(PK_MEDIUM);
    }
  }
  g.clock--;
  if (g.s >= (g.lap+1)*g.length) {
    award((5-g.place)*(g.lap == 2 ? 250 : 50),1,GOLD);
    pk_buzz(PK_HEAVY); pk_sound(g.place == 1 ? S_WIN : S_POWER);
    pk_burst(g.x,g.y,24,2.2f,CREAM,GOLD);
    if (g.lap == 2) {
      g.clear = g.place == 1;
      g.finish = 88;
      g.speed = 0;
      g.boost = 0;
    } else {
      g.lap++; g.lapSign = 72; g.taken = 0;
      g.clock = (36-g.lap)*PK_FPS;
    }
  } else if (!g.clock) pk_over();
}

static void bot(PkPad *p) {
  float curve = turn(g.s + 23);
  float target = curve*700 + 4*pk_sin(.017f*g.tick);
  if (g.lap) for (int i = 0; i < BOLTS; i++) {
    float d = bolt_s(i) + g.length*g.lap - g.s;
    if (d > 0 && d < 70) target = bolt_side(i);
  }
  // Aim for daylight alongside the nearest slower car.
  float nearest = 49;
  for (int i = 0; i < 3; i++) {
    Rival *r = &g.other[i];
    float d = gap_to(r->s-g.s);
    if (d <= 0 || d >= nearest || r->speed >= g.speed || pk_absf(r->side-target) >= 15) continue;
    nearest = d;
    target = r->side + (r->side < 0 ? 19 : -19);
  }
  float steer = curve*28 + .026f*(target-g.side) - g.yaw*.95f;
  p->steer = pk_clamp(steer*.63f + .06f*pk_sin(g.tick*.046f),-.62f,.62f);
  p->gas = .68f;
  if (pk_absf(curve) > .006f) p->keys |= PK_X;
  else if (g.charge >= 100) p->keys |= PK_A;
}

// The moulded chassis, shell and glass sit at different heights above the
// table. Each layer rotates about the axles, then lifts straight up the screen.
static const char chassis[][18] = {
  "....555555555....",
  "..5555555555555..",
  ".555555555555555.",
  ".555555555555555.",
  "55555555555555555",
  "5t5555555555555t5",
  "55555555555555555",
  "5t5555555555555t5",
  "55555555555555555",
  ".555555555555555.",
  ".555555555555555.",
  ".555555555555555.",
  ".555555555555555.",
  ".555555555555555.",
  ".555555555555555.",
  ".555555555555555.",
  "55555555555555555",
  "5t5555555555555t5",
  "55555555555555555",
  "5t5555555555555t5",
  "55555555555555555",
  ".555555555555555.",
  ".555555555555555.",
  "..5553333333555..",
  "....555555555...."
};
static const char shell[][18] = {
  "....555555555....",
  "..55hhhwwwhhh55..",
  ".5wwwhhwwwrhwwy5.",
  ".5wyrrrwwwrrryo5.",
  ".5hrrrrwwwrrrrd5.",
  ".5hrrrrwwwrrrrd5.",
  ".5hrrdd000ddrrd5.",
  ".5hdd5555555ddd5.",
  "5hr55nnnnnnn55rd5",
  "5555nnnnnnnnn5555",
  ".5r5annnnnnnn5d5.",
  ".5r5abnnnnnnn5d5.",
  ".5r5abnnnnnnn5d5.",
  ".5r5nbnnnnnnn5d5.",
  ".5r5nnnnnnnnn5d5.",
  ".5r55nnnnnnn55d5.",
  ".5hrr5555555rrd5.",
  ".5hrrrd000drrrd5.",
  ".5hrrrrwwwrrrrd5.",
  ".5hrrrrwwwrrrrd5.",
  ".5ddddddddddddd5.",
  ".5hho55ddd55ohd5.",
  ".5ddd5555555ddd5.",
  "..5555555555555..",
  "................."
};
static const char glass[][18] = {
  ".....5555555.....",
  "....5waaaabb5....",
  "...5waabbbnbb5...",
  "...5aabbbnnnn5...",
  "...5bbnnnnnnn5...",
  "...5hhhhwwrrd5...",
  "....hrrwwwrrd....",
  "....rrrwwwrrd....",
  "....rrrwwwrrd....",
  "....drr000rdd....",
  "...55ddddddd55...",
  "...5nbbbbbnnn5...",
  "....555555555...."
};
static const char spoiler[][18] = {
  ".555555555555555.",
  ".5hhrrrwwwrrrhd5.",
  ".5ddd5555555ddd5.",
  "..555.......555.."
};
static const char *const POINTER[] = {
  "55555555555","5wwwwwwwww5",".5yyyyyyy5.","..5ooooo5..","...5ooo5...","....5o5....",".....5....."
};

static int enamel(char ch, int id, int phase) {
  static const uint8_t paint[4][3] = {
    {ORANGE,RED,WINE},{AQUA,BLUE,NAVY},{CREAM,GOLD,ORANGE},{SKIN,PLUM,NAVY}
  };
  switch (ch) {
    case 'h': return paint[id][0];
    case 'r': return paint[id][1];
    case 'd': return paint[id][2];
    case 'o': return ORANGE;
    case 'w': return CREAM;
    case 'y': return GOLD;
    case 'a': return AQUA;
    case 'b': return BLUE;
    case 'n': return NAVY;
    case 't': return phase == 1 ? LCD2 : phase == 2 ? LCD3 : LCD4;
    default: return ch-'0';
  }
}

static void layer(const char rows[][18], int h, int y0, int x, int y,
                  float c, float s, int id, int phase) {
  for (int j = -15; j <= 15; j++) {
    int yy = y+j;
    if (yy < PK_HUD || yy >= PK_H) continue;
    float u = 8.5f - 15*c + j*s, v = 12.5f + 15*s + j*c - y0;
    for (int i = -15; i <= 15; i++, u+=c, v-=s) {
      if (u < 0 || u >= 17 || v < 0 || v >= h) continue;
      char ch = rows[(int)v][(int)u];
      if (ch != '.') pk_dot(x+i,yy,id < 0 ? LCD3 : enamel(ch,id,phase));
    }
  }
}

static void car(int x, int y, float a, int id, float speed) {
  if (x < -20 || x > PK_W+20 || y < -10 || y > PK_H+20) return;
  // 48 detents keep a straight-running toy still even on a noisy wheel.
  float rot = pk_round(a * (12/quarter)) * (quarter/12) + quarter;
  float c = pk_cos(rot), s = pk_sin(rot);
  int phase = speed < .1f ? 0 : 1 + (g.tick/4 + id) % 3;
  int lean = id ? 0 : g.bump > 12 ? 2 : g.bump > 6 ? -1 : 0;
  int hop = !id && g.clear ? pk_round(5*pk_absf(pk_sin(g.tick*.11f))) : 0;
  layer(chassis,25,0,x+2,y+3,c,s,-1,0);
  if (id ? g.other[id-1].boost : g.boost) {
    for (int k = -1; k <= 1; k+=2) {
      int len = (id ? 5 : 10) + (g.tick/2 + k*2 + 2)%6;
      for (int d = len; d >= 0; d--) {
        int fx = x + pk_round(4*k*c - (11+d)*s);
        int fy = y + pk_round(4*k*s + (11+d)*c);
        pk_disc(fx,fy,d > len-4 ? 0 : 1, d > len/2 ? ORANGE : GOLD);
        if (d < len/2) pk_dot(fx,fy,CREAM);
      }
    }
  }
  y -= hop;
  layer(chassis,25,0,x,y+1,c,s,id,phase);
  layer(shell,25,0,x,y-1+lean/2,c,s,id,phase);
  int lift = lean + (speed < .1f ? g.tick/25%2 : phase == 3);
  layer(glass,13,7,x,y-3+lift,c,s,id,phase);
  layer(spoiler,4,19,x,y-3+lean,c,s,id,phase);
  if ((g.tick + 19*id)%97 < 9) {
    int shine = (g.tick+19*id)%97-4;
    int u = x + pk_round(shine*c+3*s), v = y+lift-3+pk_round(shine*s-3*c);
    pk_box(u-1,v,3,1,CREAM); pk_box(u,v-1,1,3,CREAM);
  }
  if (!id && (g.safe || g.tick < 37 || g.clear || speed < .1f))
    pk_art(PK_ART(POINTER),x-5,y-25+pk_round(1.5f*pk_sin(g.tick*.14f)),0);
}

// A little face in the foam, and the bear on the cereal carton.
static const char *const CUP[] = {
  "..........444444444...............",
  ".......444000000000444.........",
  ".....4400wwwwwwwwwww0044.......",
  "....40www44444444444www04......",
  "...40ww44kkkkkkkkkkk44ww04.....",
  "..40ww4kkssssssssssskk4ww04....",
  "..4ww4ksskkkkkkkkkkkssk4ww4....",
  ".40w4kskkksskkkksskkkksk4w04...",
  ".4ww4skkkswwsssswwskkkks4ww4...",
  ".4w4kskkswwwwwwwwwwskkksk4w4...",
  "40w4skkkswwwwwwwwwwskkkks4w04..",
  "4ww4skksww4wwwwww4wwskkks4ww4..",
  "4ww4skksww4ww44ww4wwskkks4ww444",
  "4ww4skkswwwwwwwwwwwwskkks4ww4004",
  "4ww4skkkswwwwwwwwwwskkkks4ww4ww04",
  "4ww4skkkksssssssssskkkkks4ww41104",
  "40w4kskkkkkkkkkkkkkkkkksk4w0414404",
  ".4ww4sskkksskkkkkkkkkkss4ww4.3404",
  ".40w4kksssskkkkkkkkssssk4w04.3404",
  ".40ww4kkkkssssssssskkkk4ww0444004",
  "..40ww44kkkkkkkkkkkkk44ww0400004.",
  "..410www44kkkkkkkkk44www0141114..",
  "...4100www444444444www00114444...",
  "....42100wwwwwwwwwww001124.......",
  ".....42210000000000011224........",
  ".......4422111111122244..........",
  "..........444444444.............."
};
static const char *const STEAM[] = {
  "..00.",".00..",".0...","..0..","..00.","...0.","..00.",".00..",".0..."
};
static const char *const BOX[] = {
  "...444444444444444444444444",
  "..40wwwwwwwwwwwwwwwwwwwww04",
  ".40000000000000000000000014",
  "444444444444444444444444424",
  "4yyyyyyyyyyyyyyyyyyyyyyo424",
  "4ywwyyyyyywwwwyyyyyywwyo424",
  "4ywwyyyywwwwwwwwyyyywwyo424",
  "4yyyykkkkwwwwwwkkkkyyyyo424",
  "4yyykssskkkkkkkssskyyyyo424",
  "4yyyksskkkkkkkkksskyywyo424",
  "4wwykkkkssssssskkkkyywyo424",
  "4wwykkkssssssssskkkyyyyo424",
  "4yyykss55sssss55sskyyyyo424",
  "4yyykss55swwws55sskyywyo424",
  "4yyksssssww5wwssssskwwyo424",
  "4yykssssswwwwwssssskyyyo424",
  "4yyykkssss555sssskkyyyyo424",
  "4ywwyykkssssssskkyyywwyo424",
  "4ywwyyyykkkkkkkyyyyywwyo424",
  "4yyyyyyyyyyyyyyyyyyyyyyo424",
  "4yyoooyyooooyyyoooyyyyyo424",
  "4yowyooyowyooyoowoooyyyo424",
  "4wwwwwwwwwwwwwwwwwwwwwwo424",
  "40wwwwwwwwwwwwwwwwwwww00424",
  "4y0000000000000000000001424",
  "4yy10000000000000000001o424",
  "4yyy111111111111111111oo44.",
  "4444444444444444444444444.."
};
static const char *const SPOON[] = {
  "....4444....",
  "..44000044..",
  ".40ww001124.",
  ".4ww0221114.",
  "40w032211114",
  "4ww322111004",
  "4w0321110004",
  "4w03211000w4",
  "4w0211000ww4",
  "40111000ww04",
  ".410000ww04.",
  ".4100www014.",
  "..41100024..",
  "...421124...",
  "....4114....",
  "....4014....",
  "....4014....",
  "....4014....",
  "....4014....",
  "....4014....",
  "....4014....",
  "....4014....",
  "....4014....",
  "....4014....",
  "....4014....",
  "....4014....",
  "...40w014...",
  "...40w014...",
  "...40w014...",
  "...401124...",
  "....4444...."
};
static const char *const LOOP[] = {
  "..kkk..",".kwwsk.","kwskskk","ksk..sk","kskkksk",".ksskk.","..kkk.."
};
static const char *const CRUMB[] = {
  "............kk....","..kkk......kskk...",".kwwsk......kk....",
  "ksssskk...........","ksskkk.......k....",".kkk..k...........","..........kk......"
};
static const char *const GRAIN[] = {
  "..........22222222......","......2222........22222.","222222....2222.........2",
  "........22....22........","...........222....222...","...22222222...2222......"
};

enum { ACROSS = 4 };

static void object(PkArt art, int x, int y, int flags) {
  int w = pk_art_w(art), h = art.h;
  int dx = flags & ACROSS ? h : w, dy = flags & ACROSS ? w : h;
  if (x+dx+3 < 0 || x-dx >= PK_W || y+dy+4 < PK_HUD || y-dy >= PK_H) return;
  for (int pass = 0; pass < 2; pass++)
  for (int j = 0; j < h; j++) {
    const char *row = art.rows[j];
    for (int i = 0; row[i]; ) {
      char a = row[i];
      if (a == '.') { i++; continue; }
      int first = i++;
      while (row[i] && row[i] != '.' && (!pass || row[i] == a)) i++;
      int u = 2*first-w, v = 2*j-h;
      int length = (i-first)*2;
      int width = flags & ACROSS ? 2 : length, height = flags & ACROSS ? length : 2;
      if (flags & ACROSS) { int t = u; u = v; v = t; }
      if (flags & PK_FLIP_X) u = -u-width;
      if (flags & PK_FLIP_Y) v = -v-height;
      if (!pass) { pk_box(x+u+3,y+v+4,width,height,LCD2); continue; }
      int c = a == 'k' ? BROWN : a == 's' ? SKIN : a == 'w' ? CREAM :
              a == 'y' ? GOLD : a == 'o' ? ORANGE : a == 'p' ? PLUM :
              a == 'n' ? NAVY : a == 'b' ? BLUE : a == 'a' ? AQUA : a-'0';
      pk_box(x+u,y+v,width,height,c);
    }
  }
}

static void mug(int x, int y) {
  object(PK_ART(CUP),x,y,0);
  if (g.tick%204 > 192) {
    pk_box(x-14,y-5,2,2,CREAM);
    pk_box(x,y-5,2,2,CREAM);
  }
  for (int i = 0; i < 2; i++) {
    int t = (g.tick + i*30)%60;
    pk_art(PK_ART(STEAM),x-14+13*i+pk_round(2*pk_sin(.1f*t)),y-20-t/4,(t/25)%2);
  }
}

static void carton(int x, int y) {
  object(PK_ART(BOX),x,y,0);
  if (g.tick%173 < 9) {
    pk_box(x-13,y-4,4,2,SKIN);
    pk_box(x+1,y-4,4,2,SKIN);
  }
}

static void kitchen(int x, int y) {
  mug(x+137,y+87);
  mug(x-321,y+108);
  mug(x-65,y-67);
  mug(x+251,y+391);
  carton(x+143,y+210);
  carton(x-203,y+52);
  carton(x+73,y+472);
  carton(x-456,y+44);
  object(PK_ART(SPOON),x+266,y+159,0);
  object(PK_ART(SPOON),x+292,y+147,0);
  object(PK_ART(SPOON),x+12,y+296,PK_FLIP_Y);
  object(PK_ART(SPOON),x-234,y+162,0);
  object(PK_ART(SPOON),x+79,y+74,0);
  static const int16_t cereal[][2] = {
    {-100,49},{-87,51},{-83,60},{-54,53},{-26,-49},{-9,-55},{27,-49},{55,53},
    {39,47},{93,-53},{163,-39},{183,-30},{212,-23},{249,10},{270,96},
    {159,139},{149,145},{152,156},{259,231},{267,249},{274,244},{129,264},
    {146,307},{151,321},{131,341},{220,396},{149,442},{18,349},{55,350},
    {-53,432},{-114,369},{-116,348},{-9,274},{-36,226},{-42,210},
    {-111,161},{-140,157},{-169,169},{-194,260},{-203,273},{-272,159},
    {-311,159},{-339,136},{-435,126},{-422,20},{-388,-18},{-251,-55},
    {-245,-48},{-164,47},{-128,-52}
  };
  for (int i = 0; i < (int)(sizeof cereal/sizeof *cereal); i++) {
    int u = x+cereal[i][0], v = y+cereal[i][1];
    if (u < -22 || u > 205 || v < 0 || v > 134) continue;
    if (i%3) pk_art(PK_ART(LOOP),u-3,v-3,0);
    else pk_art(PK_ART(CRUMB),u-8,v-3,0);
  }
}


// Desk. A folded page, a cat drawn in the margin and a chewed pencil.
static const char *const PENCIL[] = {
  ".........44444444444444444444444444444444.",
  ".......44ywwwwwwwwwwwwwwwwwwwwww40004pppp4",
  ".....44sssyyyyyyyyyyyyyyyyyyyyyy41114pspp4",
  "...44sssssyyyyyyyyyyyyyyyyyyyyyy43334pppp4",
  ".444sssssyyyyyyyyyyyyyyyyyyyyyyy40004pppp4",
  "4555ssssssoooooooooooooooooooooo41114pppp4",
  ".445ssssssoooooooooooooooooooooo42224pppp4",
  "...44kkkkkoooooooooooooooooooooo43334pppp4",
  ".....44kkkoooooooooooooooooooooo42224ppp34",
  ".......4444444444444444444444444444444444."
};
static const char *const CLIP[] = {
  "...44444444444444444444...",
  ".440000000000000000000044.",
  "40144444444444444444444004",
  "404...44444444444444...404",
  "404..4000000000000004..404",
  "404..404444444444444...404",
  "404..404...............404",
  "404..400444444444444444014",
  "404...4100000000000000114.",
  "404....44444444444444444..",
  "400444444444444444444.....",
  ".410000000000000000004....",
  "..4444444444444444444....."
};
static const char *const ERASER[] = {
  ".44444444444444444444444.",
  "4wwwwwwwwwwwww00000000004",
  "4w000000000004aaaaaaaan14",
  "4w000000000004abbbbbbnn14",
  "4w000000000004abbbbbbbn14",
  "40000000000004abbbbbbnn14",
  "40000000000004abbbbbbbn14",
  "40000000000004abbbbbbnn14",
  "41111111111114bnnnnnnnn24",
  ".44444444444444444444444."
};
static const char *const CAT[] = {
  "..44...........44..",
  "..404.........404..",
  "..400444444444004..",
  ".40000000000000004.",
  ".40004000000040004.",
  "4000040004000400004",
  "4330000040400000334",
  "4000000000000000004",
  ".44400000000000444.",
  "..404444444444404..",
  "..400000000000004..",
  ".40000000000000004.",
  ".40004000000040004.",
  "4000040000000400004",
  "4444444444444444444"
};
static const char *const SCRAP[] = {
  "...3333..",".3300003.","30000003.","3000033..",".3333...."
};
static const char *const STAR[] = {
  "...4...", "..404..", "4400044", ".40004.", "..404..", "..4.4.."
};

static void notebook(int x, int y) {
  if (x < -115 || x > PK_W+10 || y < -140 || y > PK_H+15) return;
  pk_box(x+4,y+6,105,131,LCD2);
  pk_box(x,y,105,132,LCD4);
  pk_box(x+1,y+1,103,130,LCD1);
  pk_box(x+1,y+1,103,127,LCD0);
  for (int i = 0; i < 12; i++) pk_box(x+2,y+14+i*10,101,1,LCD1);
  pk_box(x+16,y+2,1,125,LCD2);
  for (int i = 0; i < 8; i++) {
    int u = x+8+i*12;
    pk_disc(u,y+6,2,LCD4);
    pk_box(u-2,y-4,4,11,LCD4);
    pk_box(u-1,y-3,1,9,LCD0);
  }
  object(PK_ART(CAT),x+41,y+43,0);
  if (g.tick%208 > 193) {
    pk_box(x+32,y+36,2,2,LCD0);
    pk_box(x+48,y+36,2,2,LCD0);
  }
  pk_art(PK_ART(STAR),x+69,y+23,0);
  pk_art(PK_ART(STAR),x+79,y+42,0);
  pk_art(PK_ART(STAR),x+29,y+63,0);
  pk_tri(x+84,y+128,x+104,y+108,x+104,y+128,LCD2);
  pk_tri(x+84,y+128,x+84,y+108,x+104,y+108,LCD4);
  pk_tri(x+85,y+125,x+85,y+109,x+101,y+109,CREAM);
}

static void desk(int x, int y) {
  notebook(x-118,y+38);
  notebook(x+98,y+82);
  notebook(x+283,y+235);
  notebook(x-199,y+241);
  notebook(x+4,y+300);
  object(PK_ART(PENCIL),x-74,y-51,0);
  object(PK_ART(PENCIL),x-295,y+146,ACROSS);
  object(PK_ART(PENCIL),x+316,y+122,PK_FLIP_X);
  object(PK_ART(PENCIL),x+73,y+461,0);
  object(PK_ART(PENCIL),x+456,y+308,ACROSS|PK_FLIP_Y);
  object(PK_ART(ERASER),x+93,y+53,0);
  object(PK_ART(ERASER),x-156,y+148,ACROSS);
  object(PK_ART(ERASER),x+219,y+352,PK_FLIP_X);
  object(PK_ART(ERASER),x-269,y+378,0);
  static const int16_t clips[][2] = {
    {-24,-55},{42,58},{110,-56},{245,-5},{272,72},{166,203},{401,158},
    {446,219},{333,302},{374,449},{255,478},{167,354},{31,346},{-29,469},
    {-119,348},{-213,429},{-281,282},{-174,222},{-290,123},{-247,-13},{-129,-54}
  };
  for (int i = 0; i < (int)(sizeof clips/sizeof *clips); i++) {
    int u = x+clips[i][0], v = y+clips[i][1];
    if (u < -24 || u > 221 || v < -10 || v > 154) continue;
    pk_art_mid(PK_ART(CLIP),u,v,i%4);
    pk_art(PK_ART(SCRAP),u+14,v+8,i%4);
    if (i%2) pk_art(PK_ART(SCRAP),u-8,v-15,0);
  }
}

// Workshop. The open jaw and the ring of the spanner are cut from one
// piece. Keep the bare metal in LCD tones, with colour on the tool handles.
static const char *const SPANNER[] = {
  "....44....44....",
  "...404....404...",
  "..40w4....4004..",
  ".40ww4....40114.",
  ".40ww4....40014.",
  "40ww04....410114",
  "40w0044..4400114",
  "40w0011441000114",
  "40w0000000000114",
  ".40000000001124.",
  ".41000000011224.",
  "..410000011224..",
  "...4100011224...",
  "....40w01124....",
  ".....4w0114.....",
  ".....4w0314.....",
  ".....4w0314.....",
  ".....403214.....",
  ".....403214.....",
  ".....403214.....",
  ".....403214.....",
  ".....403214.....",
  ".....403214.....",
  ".....403214.....",
  ".....403214.....",
  ".....403214.....",
  ".....400114.....",
  ".....40w014.....",
  "....40ww0014....",
  "...40ww000114...",
  "..40w004400114..",
  "..4w044..44114..",
  ".40w04....40124.",
  ".4w004....40124.",
  ".40004....40124.",
  ".410144..441224.",
  "..410114411224..",
  "..421111112224..",
  "...4222222224...",
  "....44444444...."
};
static const char *const DRIVER[] = {
  "...44444...",
  "..4aaawa4..",
  ".4abbbbba4.",
  "4abnnnnbbb4",
  "4abbbbbbnb4",
  "4wbaaaabnb4",
  "4abbbbbbnb4",
  "4abbbbbbnb4",
  "4abbbbbbnb4",
  "4abbbbbbnb4",
  "4abaaaabnb4",
  "4abnnnnbbn4",
  ".4abbbbbn4.",
  "..4abbbn4..",
  ".4aaaaaan4.",
  ".4nnnnnnn4.",
  "..4444444..",
  "...4w014...",
  "...4w014...",
  "...4w014...",
  "...4w014...",
  "...4w014...",
  "...4w014...",
  "...4w014...",
  "...4w014...",
  "...4w014...",
  "...4w014...",
  "...4w014...",
  "...4w014...",
  "..40ww014..",
  "..4100114..",
  "..4222224..",
  "...44444..."
};
static const char *const NUT[] = {
  "....4444444....","...400000004...","..40wwww01114..",".40w0444441114.",
  ".4004.....4114.","4004.......4114","4004.......4124","4114.......4124",
  "4114.......4124",".4114.....4124.",".4211444441224.","..42111111224..",
  "...422222224...","....4444444...."
};
static const char *const RIVET[] = {
  "..333..",".300023","3000323","3003023","3030023",".32223.","..333.."
};
static const char *const COG[] = {
  "........44444........",
  "..44....40004....44..",
  ".40044..40004..44004.",
  ".40ww44400w004440014.",
  "..40wwwwwwww0000014..",
  "..40wwww00000000114..",
  "...40w0004440000114..",
  "...4000441114401124..",
  "444400041...140112444",
  "40000041.....14111114",
  "40w00041.....14111114",
  "40000041.....14112224",
  "444401041...140122444",
  "...4011044444011224..",
  "...4011100000112224..",
  "..40111111111222224..",
  "..41112222222222224..",
  ".4012444222224441224.",
  ".41144..42224..44224.",
  "..44....42224....44..",
  "........44444........"
};

static void workshop(int x, int y) {
  for (int j = -1; j <= 7; j++) for (int i = -4; i <= 2; i++) {
    int u = x+i*128+44, v = y+j*82-32;
    if (u < -130 || u >= PK_W || v < -82 || v >= PK_H) continue;
    pk_frame(u,v,128,82,LCD2);
    pk_box(u+1,v+1,126,1,LCD0);
    pk_box(u+1,v+2,1,79,LCD0);
    pk_art(PK_ART(RIVET),u+6,v+6,0);
    pk_art(PK_ART(RIVET),u+115,v+69,0);
    pk_box(u+61,v+51,17,1,LCD0);
    pk_box(u+55,v+54,14,1,LCD0);
  }
  object(PK_ART(SPANNER),x-41,y-58,ACROSS);
  object(PK_ART(SPANNER),x+171,y+106,0);
  object(PK_ART(SPANNER),x+57,y+359,0);
  object(PK_ART(SPANNER),x-260,y+348,ACROSS|PK_FLIP_X);
  object(PK_ART(SPANNER),x-340,y+267,PK_FLIP_Y);
  object(PK_ART(DRIVER),x+115,y+52,ACROSS);
  object(PK_ART(DRIVER),x+298,y+78,PK_FLIP_Y);
  object(PK_ART(DRIVER),x+100,y+289,ACROSS);
  object(PK_ART(DRIVER),x-165,y+83,0);
  object(PK_ART(DRIVER),x-473,y+299,0);
  object(PK_ART(DRIVER),x-143,y+469,ACROSS);
  static const int16_t bits[][2] = {
    {-99,-57},{-129,53},{23,-47},{116,-59},{247,-30},{308,157},
    {166,167},{118,151},{221,257},{143,274},{37,159},{-31,202},
    {-84,280},{-74,326},{31,411},{-36,459},{-140,346},{-291,481},
    {-433,411},{-341,342},{-463,229},{-387,130},{-271,251},{-311,111},
    {-284,34},{-216,-38},{-148,-51}
  };
  for (int i = 0; i < (int)(sizeof bits/sizeof *bits); i++) {
    int u = x+bits[i][0], v = y+bits[i][1];
    if (u < -18 || u > 212 || v < -10 || v > 148) continue;
    if (i%3 == 0) {
      float a = (g.tick%240)*quarter/60;
      pk_art_turn(PK_ART(COG),u+.5f,v+2.5f,a,1,PK_FLASH(LCD2));
      pk_art_turn(PK_ART(COG),u+.5f,v+.5f,a,1,0);
    } else {
      pk_art_mid(PK_ART(NUT),u+1,v+2,PK_FLASH(LCD2));
      pk_art_mid(PK_ART(NUT),u,v,0);
    }
  }
}

// Board seams, the occasional knot, and the edge of a woven tea towel.
static void table(int x, int y) {
  pk_clear(LCD1);
  if (g.table == 2) { workshop(x,y); return; }
  for (int j = -2; j <= 9; j++) {
    int v = y + j*61-23;
    if (v < -62 || v > PK_H) continue;
    pk_box(0,v,PK_W,1,LCD3);
    pk_box(0,v+1,PK_W,1,LCD0);
    for (int i = -4; i <= 4; i++) {
      int u = x+i*153+(j&1)*78;
      if (u < -154 || u > PK_W) continue;
      pk_box(u+5,v+7,28,1,LCD0);
      pk_box(u+36,v+8,22,1,LCD0);
      pk_box(u+41,v+49,47,1,LCD2);
      pk_box(u+84,v+48,12,1,LCD2);
      pk_box(u+119,v+32,19,1,LCD0);
      pk_art(PK_ART(GRAIN),u+63,v+17,0);
    }
  }
  if (g.table == 0) {
    for (int i = 0; i < 2; i++) {
      int left = x + (i ? -345 : 52), top = y + (i ? 29 : -41);
      if (left > PK_W || left < -138 || top >= PK_H || top < -222) continue;
      pk_box(left-2,top-2,138,222,LCD3);
      pk_box(left-1,top-1,136,220,LCD0);
      for (int j = 0; j < 22; j++) for (int k = 0; k < 13; k++)
        pk_box(left+2+k*10,top+j*10,10,10,(j&1)+(k&1));
    }
    kitchen(x,y);
  } else desk(x,y);
}

static void strip(Road a, Road b, float l, float r, int color) {
  float x1 = a.x + l*a.nx, y1 = a.y + l*a.ny;
  float x2 = b.x + l*b.nx, y2 = b.y + l*b.ny;
  float x3 = b.x + r*b.nx, y3 = b.y + r*b.ny;
  float x4 = a.x + r*a.nx, y4 = a.y + r*a.ny;
  pk_tri(x1,y1,x2,y2,x3,y3,color);
  pk_tri(x1,y1,x3,y3,x4,y4,color);
}

static void arrow(Road a, int ink) {
  for (int k = -1; k <= 1; k+=2) {
    float x = a.x - 5*a.ny + 6*k*a.nx, y = a.y + 5*a.nx + 6*k*a.ny;
    pk_tri(a.x,a.y,a.x+4*a.ny,a.y-4*a.nx,x,y,ink);
    pk_tri(a.x,a.y,x-4*a.ny,y+4*a.nx,x,y,ink);
  }
}

static const char *const CLOTH[][8] = {
  {"555555555555555","5www555www55555","5www555www55555","5www555www55555",
   "5555www555www55","5555www555www55","5555www555www55","555555555555555"},
  {"55555555.......","5www555w555555.","5www555www55555","5www555www55555",
   "5555www55w55555","5555www555www55","5555www555www55","55555555555555."}
};
static const char *const BEND[] = {
  ".5555555555555.","500000000000005","500550055000005","500055005500005",
  "500005500550005","500000550055005","500005500550005","500055005500005",
  "500550055000005","500000000000005",".5555555555555."
};

static void track(int x, int y) {
  for (int pass = 0; pass < 2; pass++) for (int i = 0; i < SECTIONS; i++) {
    Road a = g.path[i], b = g.path[i+1];
    a.x += x; a.y += y;
    if (a.x < -48 || a.x > PK_W+48 || a.y < -38 || a.y > PK_H+48) continue;
    b.x += x; b.y += y;
    if (!pass) {
      a.y += 3; b.y += 3;
      strip(a,b,-38,-33,LCD3);
      strip(a,b,33,38,LCD3);
      continue;
    }
    // Lay each band only once. Neighbouring triangles share their endpoints.
    strip(a,b,-30,30,LCD2);
    int stripe = ((i/2)&1) ? LCD4 : LCD0;
    for (int side = -1; side <= 1; side += 2) {
      strip(a,b,side*30,side*31,LCD0);
      strip(a,b,side*31,side*32,LCD4);
      strip(a,b,side*32,side*37,stripe);
      strip(a,b,side*37,side*38,LCD5);
    }
    if (i > 1 && i < SECTIONS-2 && (i%24 < 8 || i%24 > 12) && i%4 == 0)
      strip(a,b,-1,1,LCD1);
    if (i%11 == 3) strip(a,b,25,26,LCD1);
    if (i%13 == 1) strip(a,b,-27,-26,LCD1);
  }
  for (int i = 10; i < SECTIONS-16; i+=24) {
    Road a = g.path[i];
    a.x += x; a.y += y;
    arrow(a,LCD0);
    a.x += 7*a.ny; a.y -= 7*a.nx;
    arrow(a,LCD0);
  }
  // A board on the outside of each bend points along the exit.
  for (int i = 0; i < SECTIONS; i++) {
    Road a = g.path[i], b = g.path[i+1];
    if (pk_absf(a.nx) > .001f && pk_absf(a.ny) > .001f) continue;
    if (pk_absf(b.nx) < .001f || pk_absf(b.ny) < .001f) continue;
    int k = a.nx*b.ny > a.ny*b.nx ? 1 : -1;
    int u = x+pk_round(a.x - k*47*a.nx), v = y+pk_round(a.y - k*47*a.ny);
    if (u < -14 || u > PK_W+14 || v < 0 || v > PK_H+14) continue;
    int across = pk_absf(a.nx) > .5f;
    int w = across ? 15 : 11, h = across ? 11 : 15;
    pk_box(u+2-w/2,v+2-h/2,w,h,LCD3);
    pk_art_turn(PK_ART(BEND),u+.5f,v+.5f,pk_atan2(k*a.ny,k*a.nx),1,0);
  }
  pk_box(x-1,y-50,2,13,LCD5);
  pk_art(PK_ART(CLOTH[(g.tick/13)%2]),x-1,y-53,0);
  pk_box(x-6,y-30,12,60,LCD5);
  for (int j = 0; j < 15; j++) for (int i = 0; i < 3; i++) {
    if ((i+j)%2 == 0) pk_box(x-6+i*4,y-30+j*4,4,4,CREAM);
  }
  for (int i = 0; i < 4; i++) {
    int gx = x-99+i*24, gy = y+(i&1 ? -12 : 12);
    pk_box(gx,gy-9,2,18,LCD0);
    pk_box(gx+2,gy-9,5,2,LCD0);
    pk_box(gx+2,gy+7,5,2,LCD0);
  }
  for (int i = 1; i < g.nmarks; i++) {
    const Mark *m = &g.marks[i], *p = m-1;
    int u = x+m->x[0], v = y+m->y[0];
    if (!m->join || u < -24 || u > PK_W+24 || v < -24 || v > PK_H+24) continue;
    for (int j = 0; j < 2; j++)
      pk_line(x+p->x[j],y+p->y[j],x+m->x[j],y+m->y[j],LCD4);
  }
}

static const char *const BOLT[] = {
  ".....55555.","....5wwyy5.","...5wwyy5..","..5wwyy5...",".5wwyyy555.",
  "5wyyyyyyo5.","5555yyyo5..","...5yyo5...","..5yyo5....",".5yo5......",".555......."
};
static const char *const CUP_ICON[] = {
  ".5555555.","55wyyyo55","5ywyyyoy5","555yyo555","..5yo5...","...55....","..5yy5...",".5555555."
};
static const char *const FLAG_ICON[] = {
  "555555555","5ww55ww55","5ww55ww55","555ww55ww","555ww55ww","555555555","5........","5........"
};
static const char *const CHARGE_ICON[] = {
  "...55555","..5wyy5.",".5wyy5..","5wyyy55.","555yyo5.","..5yo5..",".5yo5...",".555...."
};

static void map_dot(float s, int id, float x, float y) {
  static const uint8_t colors[] = {RED,BLUE,GOLD,PLUM};
  Road r = road(s);
  int u = pk_round(x+r.x*.057f), v = pk_round(y+r.y*.057f);
  pk_disc(u,v,id ? 2 : 3,LCD5);
  pk_disc(u,v,id ? 1 : 2,colors[id]);
  if (!id) pk_dot(u-1,v-1,CREAM);
}

static void mini_map(void) {
  float x = g.table == 0 ? 174 : g.table == 1 ? 164 : 173;
  float y = 99;
  for (int p = 0; p < 2; p++) for (int i = 0; i < SECTIONS; i+=2) {
    Road r = g.path[i];
    int u = pk_round(x+r.x*.057f), v = pk_round(y+r.y*.057f);
    if (p) pk_dot(u,v,LCD0);
    else pk_box(u-1,v-1,3,3,LCD5);
  }
  for (int i = 0; i < 3; i++) map_dot(g.other[i].s,i+1,x,y);
  map_dot(g.s,0,x,y);
}

static void hud(void) {
  pk_hud(0,0,(g.clock+59)/60);
  pk_art(PK_ART(CUP_ICON),35,1,0);
  pk_num(47,2,g.place,LCD5);
  pk_art(PK_ART(FLAG_ICON),61,1,0);
  pk_num(72,2,g.lap+1,LCD5);
  pk_sign(78,2,'/',LCD4);
  pk_num(84,2,3,LCD5);
  pk_art(PK_ART(CHARGE_ICON),98,1,0);
  pk_box(106,1,44,8,LCD5);
  pk_box(108,3,40,4,LCD3);
  pk.charge = g.boost ? g.boost/66.f : g.charge/100.f;
  int n = (int)(40*pk.charge);
  pk_box(108,3,n,4,g.boost ? ORANGE : GOLD);
  pk_box(108,3,n,1,CREAM);
  if (g.charge == 100) pk_box(108+(g.tick*2%38),3,3,4,CREAM);
}

static void numbers(void) {
  for (int i = 0; i < 2; i++) if (g.prize[i].life) {
    Prize f = g.prize[i];
    int y = f.y - (36-f.life)/3;
    int n = f.value < 0 ? -f.value : f.value;
    char sign = f.value < 0 ? '-' : '+';
    for (int j = 0; j < 5; j++) {
      int u = f.x + (j == 0) - (j == 1), v = y + (j == 2) - (j == 3);
      int color = j == 4 ? f.color : LCD5;
      pk_sign(u,v,sign,color); pk_num(u+6,v,n,color);
    }
  }
}

static void draw(void) {
  int x = 96-pk_round(g.cx), y = mid_y()-pk_round(g.cy);
  table(x,y);
  track(x,y);
  if (g.lap) for (int i = 0; i < BOLTS; i++) if (!(g.taken & (1 << i))) {
    Road r = road(bolt_s(i));
    int u = x+pk_round(r.x+bolt_side(i)*r.nx), v = y+pk_round(r.y+bolt_side(i)*r.ny);
    pk_box(u-4,v+4,9,2,LCD3);
    pk_art(PK_ART(BOLT),u-5,v-7+pk_round(2*pk_sin(g.tick*.1f+i)),0);
  }
  for (int i = 0; i < 3; i++) {
    const Rival *v = &g.other[i];
    Road r = road(v->s);
    car(x+pk_round(r.x+v->side*r.nx),y+pk_round(r.y+v->side*r.ny),
        pk_atan2(-r.nx,r.ny)+v->skid,i+1,v->speed);
  }
  pk_bits_draw(-x,-y);
  int hx = x+pk_round(g.x), hy = y+pk_round(g.y);
  car(hx,hy,g.angle,0,g.speed);
  if (!pk.demo) mini_map();
  numbers();
  if (g.lapSign || g.finish || !g.clock) {
    PkWordId word = g.clock ? W_LAP : W_TIME_UP;
    if (g.finish) word = g.clear ? W_STAGE_CLEAR : W_FINISH;
    pk_box(56,15,80,12,LCD5);
    pk_say(word,g.lap+1,96,16,8,PK_MIDDLE,GOLD);
  }
  hud();
}

const PkGame pk_tiny_drift = {
  "tiny-drift", "TINY DRIFT", "Hold DRIFT in the bends to charge BOOST.", PK_WHEEL,
  .left = { PK_X, "DRIFT", "tire" }, .right = { PK_A, "BOOST", "boost", 1 },
  .start = start, .step = step, .draw = draw, .bot = bot
};
