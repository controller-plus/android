// STAR SWARM. Two thumbs, a bubble ship and a jar full of hungry stars.
#include "../pocket.h"

// The canopy slides on the rim when banking. The little pilot looks down the gun.
static const char *const DOME[] = {
  ".....wwwwwww.....",
  "...wwwwaaaaaww...",
  "..wwaaaabbbbaaw..",
  ".wwaabnnnnnnnbaw.",
  ".waab55555555nba.",
  "wwab5555555555nbw",
  "wab555555555555ba",
  "wab555555555555ba",
  "wabn5555555555nba",
  ".abnn55555555nnb.",
  "..abbbbbbbbbbba.." };
static const char *const RIM[] = {
  "....wwwwwwwwwwwwwww....",
  "..wwwwwaaaaaaaaaaaaww..",
  ".wwbbnnnnnnnnnnnnnbbaw.",
  "wabnwyynbbnwyynbbnwynba",
  "abnnoyonnnnoyonnnnoynba",
  ".abbbnnnnnnnnnnnnbbbba.",
  "...aabbbbbbbbbbbbbaa...",
  "......aaaaaaaaaaa......" };
static const char *const BANK[] = {
  "..............wwwww....",
  ".......wwwwwwwwwwaaww..",
  "....wwwwwaaaabbbbbbbaw.",
  "..wwwaabbbnnnnnnnyynba.",
  ".wabnnnnnnnwyynnnonnba.",
  "wanbwyynnnnoyonnbbbba..",
  "abnnoyonnbbbbbbaaaa....",
  ".abbbbbbbaaaaaa........",
  "...aaaaaa.............." };
static const char *const OUCH[] = {
  "......wwwwwwwwwww......",
  "....wwaaaaaaaaaaaww....",
  "...wabnnnnnnnnnnnbaw...",
  "..wab5555555555555baw..",
  ".wab55w5w55555w5w55baw.",
  ".wab555w5555555w555baw.",
  ".wab55w5w55w55w5w55baw.",
  "..ab555555w5w555555ba..",
  "....abbbbbbbbbbbbba...." };
static const char *const JET[] = {
  "bawwwwab", "bawwwwa.", ".baawa.b", ".baaab..", "..baab..", "...ba...", "...b...." };
static const char *const JET2[] = {
  "bawwwwab", "baawwaba", "bbaawb.b", "..baab..", "..b.ba..", "....b..." };
static const char *const GUN[] = {
  ".www.", "wabnw", "wanba", "wbbba", ".aaa." };
static const char *const BOLT[] = {
  "..a..", ".awa.", "awwwa", ".awa.", "..a.." };
static const char *const STAR[] = {
  "...w...", "..wyw..", "wwwyyyo", ".wyyyo.", ".yyoyo.", ".yo.oy.", ".o...o." };
static const char *const POP[] = {
  ".....w.....", ".o...w...o.", "..w.yyy.w..", "...ywwwy...", "..ywwwwwy..",
  "wwywwwwwyww", "..ywwwwwy..", "...ywwwy...", "..w.yyy.w..", ".o...w...o.", ".....w....." };
static const char *const TWINKLE[] = {
  "..2..", "..2..", "22022", "..2..", "..2.." };

// Drifters paddle past, hunters beat their wings, twins share a shell.
static const char *const PUFF[] = {
  "....sssss....",
  "..sswworrss..",
  ".swwoorrrrrs.",
  ".sorrrrrrrrd.",
  "sorr5rrr5rrds",
  "srrr55r55rrds",
  "srrrwwrwwrdds",
  ".srdrrdrrrds.",
  ".sdrdddddrds.",
  ".srds.r.sdrs.",
  "..ss..s..ss.." };
static const char *const PUFF2[] = {
  ".....sss.....",
  "...ssworss...",
  "..swworrrrs..",
  ".sworrrrrrds.",
  ".sor5rrr5rds.",
  ".srr55r55rds.",
  ".srrwwrwwrds.",
  "..srrrdrrds..",
  ".sdrdddddrds.",
  "srrs.rrr.srrs",
  ".ss..sds..ss.",
  "......s......" };
static const char *const BAT[] = {
  ".yy.........yy.",
  ".yoy.......yoy.",
  ".yroy.ooo.yroy.",
  "..yrroorroory..",
  "yoorrrrrrrrrroy",
  "yor55rrrrr55roy",
  ".yrww55r55wwry.",
  "..yrwwdrdwwry..",
  "..orddd5dddro..",
  ".oro.orrro.oro.",
  ".oo...odo...oo.",
  ".......o......." };
static const char *const BAT2[] = {
  "......ooo......",
  "....ooorroo....",
  "...oorrrrroo...",
  "..yorrrrrrroy..",
  ".yr55rrrrr55ry.",
  "yorww55r55wwroy",
  "yorrwwdrdwwrroy",
  "yordddd5ddddroy",
  "yorooorrroooroy",
  "yoo...odo...ooy",
  "yo.....o.....oy" };
static const char *const TWINS[] = {
  ".......sss.......",
  "......swwws......",
  ".....swsppps.....",
  "..ssswspppppsss..",
  ".swwspppdpppppps.",
  "swpppdddpdddpdpps",
  "sppddrrrprrrddpps",
  ".spdr55rdr55rdps.",
  ".spdrwwrdrwwrdps.",
  "..spdrddpddrdps..",
  ".spppdddpdddppps.",
  ".spddpppppppddps.",
  ".sds.sppdpps.sds.",
  "..s...spdds...s..",
  ".......sss......." };
static const char *const TWIN[] = {
  "...s...", ".sswss.", ".srrrs.", "sr55rds", "srwwrds", ".sddds.", ".s..ss." };
static const char *const CRAB[] = {
  "...ss.......ss...",
  "..sorsssssssros..",
  ".sorsooowwoosros.",
  ".srsrrrrrrrrrsrs.",
  "sorsr55rrr55rsros",
  "srrsrwwrrrwwrsrrs",
  ".sdssrrr5rrrssds.",
  "..s.sddrrrdds.s..",
  "....srrdddrrs....",
  ".....ssrrrss.....",
  ".......sss......." };
static const char *const PEARL[] = {
  "..sss..", ".swwrs.", "sworrds", "sorrrds", "srrrdds", ".sddds.", "..sss.." };

// The bell lifts clear of the skirt and folds down to spit pearls.
static const char *const BELL[] = {
  "..........sssssssssss..........",
  ".......ssswwwwwwsssspsss.......",
  ".....sswwwwsssssspppppppss.....",
  "....swwwssspppppppppsspppps....",
  "...swwsspppppssspppppssppprs...",
  "..swwsppppppsswssppppppppprrs..",
  "..swsspppppppssspppppppppprrs..",
  ".swsspppppppppppppppppppprrrrs.",
  ".ssspppp555ppppppppp555pprrrrs.",
  ".sspppp5w555ppppppp5w555prrrrs.",
  "ssspppp5w555ppppppp5w555pprrrrs",
  "ssppppp55555ppppppp55555pprrrrs",
  "sspppppp555pp5ppp5pp555pprrrrrs",
  "ssppprrrrppppp555ppppprrrrprrrs",
  "sspppssspppppppppppppppssspprrs",
  "spppppppppppppppppppppppprrrrrs",
  ".sppppppprrrppppppprrrppprrrds.",
  "..srrrrrdddrrrrrrrrrdddrrrrds..",
  "...sssss...sssssssss...sssss..." };
static const char *const CURLS[] = {
  "..srrrs..srrrrs..srrrs..",
  "..sprds..sprrds..sprds..",
  ".sprds..sprrds....sprds.",
  "sprds...sprds......sprds",
  "srds.....sprds......srds",
  ".sds.s....sprds.s..sdss.",
  "..sss......srdss....s...",
  "............ss.........." };
static const char *const CURLS2[] = {
  "..srrrs..srrrrs..srrrs..",
  "..sprds..sprrds..sprds..",
  "...sprds..sprrds.sprds..",
  "...sprds...sprds.sprds..",
  "..sprds...sprds...sprds.",
  ".sprds..s.srds....sprds.",
  "..sds....sss.....srds...",
  "...ss............ss....." };
static const char *const CREST[] = {
  ".....s.....",
  "s...sws...s",
  "ws..sws..sw",
  "sws.sps.sws",
  "sppsspsspps",
  ".sppppppps.",
  ".ddddddddd." };

// A sliced view through the glass. The far side of the ring passes behind the globe.
static const char *const PLANET[] = {
  ".........3333333.........",
  "......3333333333444......",
  ".....333322333344444.....",
  "...3333223333344444444...",
  "...3332333333333344444...",
  "..333333333344444444444..",
  ".33333333444444445544444.",
  ".33334444444444444444444.",
  "3334444444444444333444444",
  "3344444444443333334444444",
  "3344444433333334444444444",
  "3333333333334444444444445",
  "3333333444444444444444555",
  "3334444444444444444455555",
  "4444444444444444555555444",
  "4444444444455555544444444",
  "4444445555554444444444444",
  ".45555544444444444455554.",
  ".54444444444444455555554.",
  "..444444444445555555554..",
  "...4444445555555555554...",
  "...4455555555555555554...",
  ".....455555555555554.....",
  "......4445555555444......",
  ".........4444444........." };
static const char *const MOON[] = {
  "..333..", ".32334.", "3233444", "3334444", "3344445", ".44554.", "..444.." };
static const char *const SAT[] = {
  ".......3............",
  ".......4.......3333.",
  "........4....334434.",
  "........4....434434.",
  ".......33333.434434.",
  ".......32234343444..",
  "......334334.44.....",
  "..3333344444........",
  "334434.4444.........",
  "434434....4.........",
  "434434.....4........",
  "43444......3........",
  "44.................." };
static const char *const GLASS[] = {
  "5555555555444444",
  "5555555444333333",
  "5555544333444444",
  "5555433444...222",
  "55543344..222...",
  "554334..22......",
  "55434..2........",
  "5434..2.........",
  "5434.2..........",
  "5434.2..........",
  "434.2...........",
  "434.2...........",
  "434.............",
  "434.3...........",
  "434.............",
  "434............." };
static const char *const CRAG[] = {
  "..........33...........................",
  ".........3344..........................",
  ".......3334444.........................",
  "......334344444........................",
  "....3334434444444............44........",
  "...334443344454444.........44444.......",
  "..33444334444554444.......44444444.....",
  "333444434444555544444...44444554444....",
  "3444444444555555544444444444555544444..",
  "444444445555555555444444445555555444444",
  "444455555555555555544444455555555554444",
  "555555555555555555555555555555555555555" };
static const char *const OUTPOST[] = {
  "........................4......",
  "........................4......",
  "......................4.4......",
  "........33............444......",
  "......333444............4......",
  ".....33234444..........44......",
  "....3323444444.........44......",
  "....3444445444...33333333333...",
  "...333333333334..34444444444...",
  "...3444444444443334445544544...",
  ".33344454455444344344444444444.",
  "3444444544554444444444444444444",
  "4444444444444444444444444444444" };
static const char *const PIT[] = {
  "....33333333....", "..335555555544..", "3355555555555544", ".43333333333344." };

enum { DRIFT = 1, HUNT, SPLIT, SMALL, WALL, JELLY, SPIT };
enum { FOES = 48, SHOTS = 16, STARS = 48, POPS = 16, WARN = PK_FPS / 2 };
typedef struct {
  float x, y, vx, vy, kx, ky;
  int kind, age, hp, flash, grazed, pending;
} Foe;
typedef struct { float x, y, vx, vy; int life; } Mote;
typedef struct { int x, y, value, color, age; } Pop;

static struct Swarm {
  float x, y, vx, vy, aimX, aimY, ringX, ringY;
  int t, lives, safe, stop, dying, multi, combo, chain, shine;
  int gun, fire, manual, pressB, rings, wave;
  int next, wall, boss, bossHP, pack, rank;
  Foe foes[FOES];
  Mote shot[SHOTS], star[STARS], wake[5];
  Pop pops[POPS];
  int shotAt, starAt, popAt;
  PkPad pilot;
} g;

static float sq(float x, float y) { return x*x + y*y; }
static float range2(float x, float y) { return sq(x - g.x, y - g.y); }

static int radius(int kind) {
  static const int sizes[] = { 0, 5, 5, 7, 3, 6, 12, 2 };
  return sizes[kind];
}

static void pop(float x, float y, int value, int color) {
  if (y < 30) x += x < 96 ? 10 : -10;
  g.pops[g.popAt] = (Pop){ pk_round(x), pk_round(y), value, color, 1 };
  g.popAt = (g.popAt + 1) % POPS;
}

static void award(int value) {
  int before = pk.score;
  pk_add(value);
  if (pk.score / 1500 != before / 1500) {
    g.rings++;
    pk_sound(S_POWER);
    pk_buzz(PK_MEDIUM);
  }
}

static void points(float x, float y, int base, int color) {
  award(base * g.multi);
  pop(x, y, base * g.multi, color);
}

static void drop(float x, float y, float angle, float speed) {
  g.star[g.starAt] = (Mote){ x, y, pk_cos(angle)*speed, pk_sin(angle)*speed, 330 };
  g.starAt = (g.starAt + 1) % STARS;
}

static void collect(void) {
  if (g.chain && !--g.chain) g.combo = 0;
  for (int i = 0; i < STARS; i++) {
    Mote *s = &g.star[i];
    if (!s->life) continue;
    s->life--;
    float dx = g.x - s->x, dy = g.y - s->y, d = pk_sqrt(sq(dx, dy));
    if (d < 14 && s->life < 326) {
      s->life = 0;
      if (g.multi < 9) g.multi++;
      g.chain = 135;
      g.shine = 13;
      if (++g.combo % 3 == 0) {
        points(g.x, g.y - 9, 5, GOLD);
        pk_sound(S_GEM);
      } else {
        award(g.multi);
        pk_sound(S_COIN);
      }
      pk_buzz(PK_LIGHT);
      pk_puff(s->x, s->y, 4, GOLD);
      continue;
    }
    if (d < 34 && s->life < 322) {
      s->vx = pk_mix(s->vx, dx * 3.2f/d, .34f);
      s->vy = pk_mix(s->vy, dy * 3.2f/d, .34f);
    } else {
      s->vx *= .90f;
      s->vy *= .90f;
    }
    s->x = pk_clamp(s->x + s->vx, 6, PK_W - 7);
    s->y = pk_clamp(s->y + s->vy, PK_HUD + 6, PK_H - 7);
  }
}

// Slot zero stays free for the bell, even when the last swarm is still on screen.
static void spawn(int kind, float x, float y, float vx, float vy) {
  int i = kind == JELLY ? 0 : 1;
  while (i < FOES && g.foes[i].kind) i++;
  if (i == FOES) return;
  int hp = kind == SPLIT ? 3 : kind == HUNT && g.rank >= 5 ? 2 : 1;
  if (kind == JELLY) hp = g.bossHP = 26 + 2*g.rank;
  g.foes[i] = (Foe){ .x = x, .y = y, .vx = vx, .vy = vy, .kind = kind, .age = -WARN, .hp = hp };
}

static void visitor(int kind, int x, int y, float offset) {
  float speed = .20f + .028f*g.rank;
  float aim = pk_atan2(g.y - y, g.x - x) + offset;
  spawn(kind, x, y, speed*pk_cos(aim), speed*pk_sin(aim));
}

// Pick different stretches of glass for the marks, even when the ship hugs a side.
static int clear_entry(int x, int y) {
  if (range2(x,y) < 48*48) return 0;
  for (int i = 0; i < FOES; i++) {
    Foe *e = &g.foes[i];
    if (e->kind && sq(e->x-x,e->y-y) < 18*18) return 0;
  }
  return 1;
}

static void start(void) {
  g = (struct Swarm){0};
  g.x = 96;
  g.y = 61;
  g.aimX = 1;
  g.lives = 3;
  g.multi = g.rings = 1;
  g.next = 69;
  g.wall = 45*PK_FPS;
  g.boss = 40*PK_FPS;
}

static void waves(void) {
  if (g.t == 1) {
    visitor(DRIFT, 174, 61, 0);
    visitor(DRIFT, 20, 79, -.32f);
    visitor(DRIFT, 124, 24, .48f);
  }
  g.rank = pk.frame / 600;
  if (g.rank > 12) g.rank = 12;
  if (pk.frame >= g.boss - WARN) {
    int right = g.x < 96;
    spawn(JELLY, right ? 149 : 42, 45, right ? -.52f : .52f, 0);
    g.boss += 40*PK_FPS;
    g.next = g.t + 130;
    pk_sound(S_WHOOSH);
  }
  if (pk.frame >= g.wall) {
    int gap = pk_range(1, 5), top = g.y > 65;
    for (int i = 0; i < 7; i++) if (i != gap)
      spawn(WALL, 18 + 26*i, top ? 20 : 119, 0, (top ? 1 : -1)*(.37f + .02f*g.rank));
    g.wall += (14 - g.rank/2)*PK_FPS;
    g.next = g.t + 60;
    pk_sound(S_TICK);
  }
  if (g.t < g.next) return;
  // Keep a lane open and leave space for both halves of every splitter.
  int count = 0;
  for (int i = 1; i < FOES; i++) {
    int k = g.foes[i].kind;
    if (k && k != SPIT) count += k == SPLIT ? 2 : 1;
  }
  int group = 2 + (g.rank >= 3 || g.pack % 2 == 0) + (g.rank >= 7);
  int side = pk_range(0, 3);
  for (int j = 0; j < group && count < 12; j++) {
    int kind = DRIFT;
    if (pk.frame >= 420 && (j == 0 || (g.rank >= 4 && j == 2))) kind = HUNT;
    if (g.rank >= 2 && j == 1 && (g.rank >= 6 || !(g.pack % 2))) kind = SPLIT;
    for (int attempt = 0; attempt < 6; attempt++) {
      int edge = (side + j + attempt) % 4;
      int x = edge < 2 ? (edge ? 181 : 10) : pk_range(18, 173);
      int y = edge < 2 ? pk_range(24, 113) : (edge == 2 ? 21 : 117);
      if (!clear_entry(x,y)) continue;
      float offset = 0;
      if (kind == DRIFT && (!g.pack || j % 2)) offset = (j % 2 ? -.35f : .35f);
      visitor(kind, x, y, offset);
      count += kind == SPLIT ? 2 : 1;
      break;
    }
  }
  g.pack++;
  g.next = g.t + (g.rank < 3 ? 79 : 106 - 5*g.rank) + (g.foes[0].kind ? 24 : 0);
}

static void kick(Foe *e, float x, float y, float power) {
  float a = pk_atan2(e->y - y, e->x - x);
  e->kx = power * pk_cos(a);
  e->ky = power * pk_sin(a);
}

static int wave_radius(void) { return 9*(25-g.wave); }

static void pulse(void) {
  g.rings--;
  g.wave = 24;
  g.ringX = g.x;
  g.ringY = g.y;
  pk_buzz(PK_HEAVY);
  pk_sound(S_POWER);
  pk_puff(g.x, g.y, 10, AQUA);
  for (int i = 0; i < FOES; i++) g.foes[i].pending = 1;
}

// The near side clears immediately. The far side moves on contact with the ripple.
static void repel(Foe *e) {
  float r = wave_radius() + radius(e->kind);
  if (sq(e->x-g.ringX, e->y-g.ringY) > r*r) return;
  e->pending = 0;
  if (e->kind == SPIT && e->age < 0) {
    pk_puff(e->x, e->y, 3, CREAM);
    e->kind = 0;
    return;
  }
  kick(e, g.ringX, g.ringY, e->kind == JELLY ? 2.1f : 4.5f);
  if (e->kind == SPIT) {
    e->vx = .45f*e->kx;
    e->vy = .45f*e->ky;
  }
  e->flash = 4;
}

// Both thumbs take effect on the first step. A quick flick survives recoil or hit stop.
static void read_pad(const PkPad *p) {
  int stick = sq(p->rx, p->ry) > .17f*.17f;
  if (stick || (p->keys & PK_A)) {
    g.fire = 6;
    g.manual = stick;
    if (stick) {
      float d = pk_sqrt(sq(p->rx, p->ry));
      g.aimX = p->rx / d;
      g.aimY = p->ry / d;
    }
  } else if (g.fire) g.fire--;
  if ((p->pressed & PK_B) || (!g.t && (p->keys & PK_B))) g.pressB = 6;
  else if (g.pressB) g.pressB--;
}

static void fly(const PkPad *p) {
  float d = pk_sqrt(sq(p->lx, p->ly));
  float v = d > .12f ? 1.55f*pk_clamp((d - .12f) / .56f, 0, 1)/d : 0;
  g.vx = pk_mix(g.vx, p->lx*v, .42f);
  g.vy = pk_mix(g.vy, p->ly*v, .42f);
  g.x = pk_clamp(g.x + g.vx, 13, PK_W - 14);
  g.y = pk_clamp(g.y + g.vy, PK_HUD + 12, PK_H - 13);
  for (int i = 0; i < 5; i++) if (g.wake[i].life) {
    g.wake[i].y += .36f;
    g.wake[i].life--;
  }
  if (!(g.t % 3) && sq(g.vx,g.vy) > .3f) {
    float tail = g.x - 4*g.vx + (g.t%2 ? 1 : -1);
    g.wake[(g.t/3)%5] = (Mote){ .x=tail, .y=g.y+10-2*g.vy, .life=15 };
  }
  if (g.pressB && g.rings && !g.wave) {
    g.pressB = 0;
    pulse();
  }
  if (g.gun) g.gun--;
  if (g.fire && !g.manual) {
    float best = 1e6f;
    for (int i = 0; i < FOES; i++) {
      Foe *e = &g.foes[i];
      if (!e->kind || e->kind == SPIT || e->age < 0) continue;
      float r = range2(e->x, e->y);
      if (r >= best || r < .01f) continue;
      best = r;
      g.aimX = (e->x - g.x) / pk_sqrt(r);
      g.aimY = (e->y - g.y) / pk_sqrt(r);
    }
  }
  if (!g.fire || g.gun) return;
  g.shot[g.shotAt] = (Mote){ g.x + 7*g.aimX, g.y + 7*g.aimY, 3.7f*g.aimX, 3.7f*g.aimY, 60 };
  g.shotAt = (g.shotAt + 1) % SHOTS;
  g.gun = g.manual ? 9 : 12;
  g.fire = 0;
  pk_sound(S_SHOOT);
}

// At the top of each beat the jelly stops, takes a breath, then lets go at once.
static void jelly(Foe *e) {
  if (e->age > 18*PK_FPS) { e->y -= 1.2f; return; }
  int phase = e->age % 126;
  if (phase == 96) {
    int n = g.rank < 8 ? 7 : 9;
    float aim = pk_atan2(g.y - e->y, g.x - e->x);
    for (int i = 0; i < n; i++) {
      float a = aim + i*(6.2831853f/n);
      float v = g.rank >= 8 && i % 2 ? 1.02f : .76f;
      spawn(SPIT, e->x + 18*pk_cos(a), e->y + 18*pk_sin(a), v*pk_cos(a), v*pk_sin(a));
    }
    pk_sound(S_TICK);
  }
  if (phase < 96) {
    if (!phase && e->age) pk_sound(S_BOUNCE);
    if ((e->x <= 26 && e->vx < 0) || (e->x >= 165 && e->vx > 0)) e->vx *= -1;
    e->x += e->vx;
    e->y = pk_mix(e->y, 54 + 19*pk_sin(e->age*.024f), .06f);
  }
}

static void pursue(Foe *e) {
  float d = pk_maxf(1, pk_sqrt(range2(e->x, e->y)));
  float speed = e->kind == SPLIT ? .31f : e->kind == SMALL ? .59f : .46f;
  speed += g.rank*.038f;
  e->vx = pk_mix(e->vx, (g.x - e->x)*speed/d, .06f);
  e->vy = pk_mix(e->vy, (g.y - e->y)*speed/d, .06f);

  // Steer around neighbours so a line of pursuers never looks like one target.
  for (int j = 0; j < FOES; j++) {
    const Foe *o = &g.foes[j];
    if (o == e || !o->kind || o->age < 0 || o->kind == SPIT) continue;
    float dx = e->x-o->x, dy = e->y-o->y, r = radius(o->kind)+radius(e->kind)+5;
    float gap = sq(dx,dy);
    if (gap >= r*r) continue;
    float push = .008f*(r/pk_maxf(1,pk_sqrt(gap)) - 1);
    e->vx += push*dx;
    e->vy += push*dy;
  }
}

static void move_foes(void) {
  // Last to move is the jelly. Its pearls get the same full 30 steps of warning.
  for (int i = FOES - 1; i >= 0; i--) {
    Foe *e = &g.foes[i];
    if (!e->kind) continue;
    if (e->flash) e->flash--;
    if (g.wave && e->pending) repel(e);
    if (++e->age < 0) continue;
    if (e->kind == JELLY) jelly(e);
    else {
      if (e->kind == HUNT || e->kind == SMALL || e->kind == SPLIT) pursue(e);
      e->x += e->vx;
      e->y += e->vy;
    }
    e->x += e->kx;
    e->y += e->ky;
    e->kx *= .91f;
    e->ky *= .91f;
    if (e->kind == JELLY && e->age < 18*PK_FPS) {
      e->x = pk_clamp(e->x, 19, 172);
      e->y = pk_clamp(e->y, 33, 105);
    } else {
      int margin = radius(e->kind) + 1;
      if (e->x < -margin || e->x > PK_W+margin || e->y < PK_HUD-margin || e->y > PK_H+margin)
        e->kind = 0;
    }
  }
}

static void hit(Foe *e) {
  int k = e->kind;
  e->flash = 4;
  if (--e->hp) {
    pk_burst(e->x, e->y, 3, .65f, SKIN, CREAM);
    pk_sound(S_TICK);
    return;
  }
  static const int worth[] = { 0, 5, 8, 14, 4, 7, 60 };
  int big = k == JELLY || k == SPLIT;
  float x = e->x, y = e->y;
  points(x, y, worth[k], big ? GOLD : CREAM);
  e->kind = 0;
  if (k == SPLIT) {
    // Open across the line of fire so neither warning hides under the ship.
    int vertical = pk_absf(x-g.x) > pk_absf(y-g.y);
    for (int side = -1; side <= 1; side += 2) {
      float dx = vertical ? 0 : side, dy = vertical ? side : 0;
      spawn(SMALL, pk_clamp(x+12*dx, 8, 183), pk_clamp(y+12*dy, 19, 119), dx*.9f, dy*.9f);
    }
  }
  if (k == JELLY) {
    for (int i = 1; i < FOES; i++) if (g.foes[i].kind == SPIT) g.foes[i].kind = 0;
    for (int i = 0; i < 7; i++) drop(x, y, i*.898f, 2.8f);
    pk_burst(x, y, 30, 2, GOLD, PLUM);
  }
  drop(x, y, pk_unit()*6.28f, 1.1f);
  pk_burst(x, y, big ? 20 : 8, big ? 1.4f : .86f, ORANGE, CREAM);
  if (big) g.stop = k == JELLY ? 4 : 2;
  pk_buzz(big ? PK_MEDIUM : PK_LIGHT);
  pk_sound(big ? S_BOOM : S_HIT);
}

static void shots(void) {
  for (int i = 0; i < SHOTS; i++) {
    Mote *s = &g.shot[i];
    if (!s->life) continue;
    s->x += s->vx;
    s->y += s->vy;
    s->life--;
    for (int j = 0; j < FOES; j++) {
      Foe *e = &g.foes[j];
      if (!e->kind || e->kind == SPIT || e->age < 0) continue;
      float r = radius(e->kind) + 3;
      if (sq(e->x - s->x, e->y - s->y) <= r*r) {
        hit(e);
        s->life = 0;
        break;
      }
    }
    if (s->x < 0 || s->x >= PK_W || s->y < PK_HUD || s->y >= PK_H) s->life = 0;
  }
}

static void contact(void) {
  if (g.safe || g.wave) return;
  for (int i = 0; i < FOES; i++) {
    Foe *e = &g.foes[i];
    if (!e->kind || e->age < 0) continue;
    float r = radius(e->kind) + 4, d = range2(e->x, e->y);
    if (d < r*r) {
      g.lives--;
      g.safe = 120;
      g.stop = 4;
      g.multi = g.multi > 1 ? g.multi/2 : 1;
      g.combo = g.chain = 0;
      if (e->kind == SPIT) e->kind = 0;
      else kick(e, g.x, g.y, 2.3f);
      for (int j = 0; j < FOES; j++) if (g.foes[j].grazed) g.foes[j].grazed = 2;
      pk_burst(g.x, g.y, 18, 1.4f, AQUA, RED);
      pk_buzz(PK_HEAVY);
      pk_sound(S_HURT);
      pop(g.x, g.y - 11, -1, RED);
      if (!g.lives) g.dying = 30;
      break;
    }
    // Pay once, on the way out. Losing a heart cancels a pending near miss.
    if (!e->grazed && d < (r+5)*(r+5)) e->grazed = 1;
    if (e->grazed == 1 && d > (r+8)*(r+8)) {
      points(e->x, e->y, 3, AQUA);
      e->grazed = 2;
      pk_sound(S_MOVE);
      pk_buzz(PK_LIGHT);
    }
  }
}

static void step(const PkPad *p) {
  read_pad(p);
  if (g.stop) { g.stop--; return; }
  pk_bits_step();
  for (int i = 0; i < POPS; i++) {
    Pop *n = &g.pops[i];
    if (n->age && ++n->age > 31) n->age = 0;
  }
  if (g.dying) {
    if (--g.dying == 19) { pk_burst(g.x, g.y, 38, 1.9f, CREAM, BLUE); pk_sound(S_BOOM); }
    if (!g.dying) pk_over();
    return;
  }
  g.t++;
  if (g.safe) g.safe--;
  if (g.wave) g.wave--;
  if (g.shine) g.shine--;
  fly(p);
  move_foes();
  waves();
  shots();
  contact();
  if (g.lives) collect();
}

static void horizon(void) {
  // The valley dips in the middle. Both lips of each crater sit on the near slope.
  static const int rim[] = {
    108,109,109,110,110,111,112,113,113,114,114,114,
    115,115,116,116,117,118,118,119,119,119,119,119,
    119,119,119,119,118,118,117,117,117,116,116,115,
    115,114,114,114,114,113,113,113,112,112,111,111
  };
  pk_art(PK_ART(CRAG), 2, 102, 0);
  pk_art(PK_ART(CRAG), 42, 111, PK_FLIP_X);
  pk_art(PK_ART(CRAG), 107, 110, 0);
  pk_art(PK_ART(CRAG), 165, 102, PK_FLIP_X);
  pk_art(PK_ART(OUTPOST), 140, 102, 0);
  pk_dot(164,101,g.t%103 < 12 ? AQUA : LCD2);
  pk_box(148,111,2,1,LCD2);
  pk_box(159,110,2,1,LCD3);
  for (int i = 0; i < 48; i++) {
    int h = rim[i];
    pk_box(4*i,h-1,4,1,LCD5);
    pk_box(4*i,h,4,1,LCD3);
    pk_box(4*i,h+1,4,10,LCD4);
    pk_box(4*i,h+5,4,8,LCD5);
  }
  pk_art(PK_ART(PIT),13,112,0);
  pk_art(PK_ART(PIT),133,117,0);
  pk_box(56,118,6,1,LCD5);
  pk_box(57,119,5,1,LCD3);
  pk_box(103,121,8,1,LCD5);
  pk_box(104,122,6,1,LCD3);
  pk_box(168,116,7,1,LCD5);
  pk_box(169,117,6,1,LCD3);
}

static void sky(void) {
  static const uint8_t field[][2] = {
    {10,35},{15,75},{20,54},{24,91},{26,28},{29,69},{35,103},{40,84},{49,60},{51,97},
    {56,22},{60,73},{62,35},{64,46},{72,90},{75,58},{81,25},{83,81},{91,43},{92,101},
    {101,28},{102,72},{111,52},{114,93},{119,22},{123,68},{131,40},{133,97},{139,80},
    {142,55},{146,25},{150,107},{155,72},{158,48},{162,87},{171,28},{172,67},{178,101},
    {181,44},{183,82},{77,111},{121,114},{14,101},{65,100},{99,87},{152,92},{43,19},
    {15,22},{42,63},{65,78},{89,60},{108,40},{123,29},{145,68},{176,58},{32,75},
    {117,79},{73,42},{96,19},{135,87},{85,102},{163,18},{104,56},{26,95}
  };
  pk_clear(LCD5);
  for (int i = 0; i < (int)(sizeof field / sizeof *field); i++) {
    int x = (field[i][0] + g.t/(i % 3 ? 9 : 18)) % PK_W;
    int y = field[i][1], glint = (g.t/10 + 7*i) % 26;
    if (i % 7 == 0 && glint < 10) pk_art(PK_ART(TWINKLE), x-2, y-2, 0);
    else if (i % 7 == 0 || glint == 10) {
      pk_box(x-1,y,3,1,LCD4);
      pk_box(x,y-1,1,3,LCD4);
      pk_dot(x,y,LCD2);
    } else pk_dot(x,y,glint < 4 ? LCD2 : i % 2 ? LCD4 : LCD3);
  }
  // A distant shooting star crosses the upper glass once every few seconds.
  int t = g.t % 397;
  if (t < 80) {
    int x = 171-2*t, y = 22+t/2;
    pk_line(x,y,x+12,y-3,LCD4);
    pk_line(x,y,x+5,y-1,LCD3);
    pk_dot(x,y,LCD2);
  }
  int x = 36, y = 37;
  pk_art(PK_ART(MOON),x+17,y+7,0);
  pk_line(x-19,y+5,x+17,y-10,LCD4);
  pk_box(x+17,y-10,6,1,LCD4);
  pk_art(PK_ART(PLANET), x-12, y-12, 0);
  static const int ring[] = {10,10,10,9,9,8,8,7,6,6,5,4,3,2,1,0,-1,-2,-3,-4,-5,-6,-7};
  for (int i = 0; i < 23; i++) {
    int u = x-23+2*i, v = y+ring[i];
    pk_box(u,v,2,2,LCD3);
    pk_box(u,v,2,1,i >= 4 && i < 16 ? LCD2 : LCD3);
  }
  pk_box(x+22,y-9,2,2,LCD3);
  pk_box(x-24,y+9,1,2,LCD3);
  pk_line(x-23,y+8,x-18,y+5,LCD4);
  int sx = 151 + pk_round(11*pk_sin(g.t*.003f));
  int sy = 32 + pk_round(5*pk_cos(g.t*.006f));
  pk_art(PK_ART(SAT), sx, sy, 0);
  pk_dot(sx+7,sy,g.t%90 < 8 ? AQUA : LCD2);
  horizon();
  pk_box(0,11,PK_W,3,LCD4);
  pk_box(0,125,PK_W,3,LCD4);
  pk_box(0,11,3,117,LCD4);
  pk_box(189,11,3,117,LCD4);
  pk_frame(1,12,190,115,LCD3);
  for (int i = 0; i < 4; i++)
    pk_art(PK_ART(GLASS), i&1 ? 176 : 0, i&2 ? 112 : 11, i);
  pk_box(16,14,19,1,LCD2);
  pk_box(38,14,5,1,LCD3);
  pk_box(4,30,1,14,LCD3);
  pk_box(161,124,15,1,LCD3);
}

static void warning(const Foe *e, int x, int y) {
  int flash = (-e->age/5) % 2;
  if (e->kind == SPIT) {
    pk_ring(x,y,2,flash ? ORANGE : RED);
    pk_dot(x,y,CREAM);
    return;
  }
  int r = e->kind == JELLY ? 14 : e->kind == SMALL ? 4 : 6;
  int c = flash ? ORANGE : RED;
  pk_disc(x,y,4,LCD5);
  for (int a = -1; a <= 1; a += 2) for (int b = -1; b <= 1; b += 2) {
    pk_line(x+a*r,y+b*r,x+a*(r-2),y+b*r,c);
    pk_line(x+a*r,y+b*r,x+a*r,y+b*(r-2),c);
  }
  pk_sign(x-2,y-3,'!',flash ? CREAM : RED);
}

static void enemy(const Foe *e, int index) {
  int x = pk_round(e->x), y = pk_round(e->y);
  if (e->age < 0) { warning(e,x,y); return; }
  int flap = ((e->age + 5*index)/10) % 2;
  int flags = e->flash >= 3 ? PK_FLASH(CREAM) : 0;
  if (e->kind == JELLY) {
    int breath = e->age % 126;
    int lift = breath > 95 ? 3 : flap;
    // Light just the lip on impact, so the face stays visible under steady fire.
    if (flags) pk_art(PK_ART(BELL), x-15, y-12+lift, flags);
    pk_art(PK_ART(BELL), x-15, y-11+lift, 0);
    pk_art(flap ? PK_ART(CURLS) : PK_ART(CURLS2), x-12, y+7+lift, 0);
    if (g.bossHP > 34) pk_art(PK_ART(CREST),x-5,y-17+lift,0);
    if (breath >= 109 || breath < 5) {
      pk_box(x-8,y-3+lift,5,5,PLUM);
      pk_box(x+4,y-3+lift,5,5,PLUM);
      pk_box(x-8,y+lift,5,1,LCD5);
      pk_box(x+4,y+lift,5,1,LCD5);
    }
    if (breath >= 96) pk_disc(x,y+2+lift,2,LCD5);
    if (flags) {
      pk_box(x-10,y+3+lift,3,1,CREAM);
      pk_box(x+8,y+3+lift,3,1,CREAM);
    }
    return;
  }
  PkArt body = PK_ART(PEARL);
  switch (e->kind) {
    case DRIFT: body = flap ? PK_ART(PUFF) : PK_ART(PUFF2); break;
    case HUNT: body = flap ? PK_ART(BAT) : PK_ART(BAT2); break;
    case SPLIT: body = PK_ART(TWINS); y += flap; break;
    case SMALL: body = PK_ART(TWIN); y += flap; break;
    case WALL: body = PK_ART(CRAB); if (e->vy < 0) flags |= PK_FLIP_Y; y += flap; break;
  }
  pk_art_mid(body,x,y,flags);
}

// Small numbers leave the full-size digits for the score line.
static void small_num(int x, int y, int value, int color) {
  static const uint8_t font[][5] = {
    {7,5,5,5,7}, {2,6,2,2,7}, {7,1,7,4,7}, {7,1,3,1,7}, {5,5,7,1,1},
    {7,4,7,1,7}, {7,4,7,5,7}, {7,1,2,2,2}, {7,5,7,5,7}, {7,5,7,1,7}
  };
  do {
    for (int j = 0; j < 5; j++) for (int i = 0; i < 3; i++)
      if (font[value%10][j] & (4>>i)) pk_dot(x+i,y+j,color);
    x -= 4;
    value /= 10;
  } while (value);
}

static void multiplier(void) {
  if (!g.lives) return;
  int x = pk_round(g.x), y = pk_round(g.y);
  int tx = x + (x > PK_W-25 ? -18 : 11), ty = y + 8 - (g.shine > 7 ? 2 : 0);
  if (ty > 117) ty = y-13;
  int c = g.shine ? CREAM : GOLD;
  pk_box(tx-1,ty-1,9,8,LCD5);
  pk_dot(tx,ty+1,c);
  pk_dot(tx+2,ty+1,c);
  pk_dot(tx+1,ty+2,c);
  pk_dot(tx,ty+3,c);
  pk_dot(tx+2,ty+3,c);
  small_num(tx+4,ty,g.multi,c);
  if (g.combo%3) pk_box(tx,ty+6,3,1,GOLD);
  if (g.combo%3 == 2) pk_box(tx+4,ty+6,3,1,GOLD);
}

static void ship(void) {
  if (!g.lives && g.dying < 20) return;
  int x = pk_round(g.x), y = pk_round(g.y);
  int hurt = g.safe > 106;
  int bank = pk_absf(g.vx) > .55f ? (g.vx < 0 ? -1 : 1) : 0;
  int blink = g.t % 187 < 6 && g.t > 6;
  int bob = (g.t/23) % 2;
  if (g.safe) {
    for (int i = 0; i < 24; i++) if (i % 6 < 4) {
      float a = i*.2618f + g.t*.06f;
      pk_dot(x+pk_round(pk_cos(a)*14),y+pk_round(pk_sin(a)*13),g.safe < 30 ? BLUE : AQUA);
    }
  }
  int recoil = g.gun >= (g.manual ? 7 : 10);
  int nx = pk_round(g.aimX * (recoil ? 9 : 11)), ny = pk_round(g.aimY * (recoil ? 9 : 11));
  if (!hurt) {
    pk_art(g.t/4%2 ? PK_ART(JET) : PK_ART(JET2),x-4-bank*2,y+(g.vy < -.4f ? 8 : 7),0);
    pk_line(x,y,x+nx,y+ny,BLUE);
    pk_line(x,y+1,x+nx,y+ny+1,AQUA);
    pk_art(PK_ART(DOME),x-8+bank,y-9+bob,0);
    int ex = x + bank + pk_round(g.aimX), ey = y-5+bob + pk_round(g.aimY);
    for (int s = -1; s <= 1; s += 2) {
      pk_box(ex+s*3-1,ey,2,blink ? 1 : 4,CREAM);
      if (!blink) pk_dot(ex+s*3,ey+3,AQUA);
    }
    if (g.shine) {
      pk_dot(ex-1,ey+2,AQUA);
      pk_dot(ex+1,ey+2,AQUA);
      pk_dot(ex,ey+3,AQUA);
    } else pk_box(ex-1,ey+3,2,1,AQUA);
  } else pk_art(PK_ART(OUCH),x-11,y-6,0);
  pk_art(bank && !hurt ? PK_ART(BANK) : PK_ART(RIM),x-11,y+1,bank < 0 ? PK_FLIP_X : 0);
  if (!hurt) pk_art(PK_ART(GUN),x+nx-2,y+ny-2,0);
}

static void draw(void) {
  sky();
  if (g.wave) {
    int r = wave_radius();
    pk_ring(pk_round(g.ringX),pk_round(g.ringY),r,AQUA);
    if (r > 6) pk_ring(pk_round(g.ringX),pk_round(g.ringY),r-6,BLUE);
  }
  for (int i = 0; i < 5; i++) {
    const Mote *m = &g.wake[i];
    if (!m->life) continue;
    int size = m->life > 9 ? 2 : 1;
    pk_box(pk_round(m->x),pk_round(m->y),size,size,m->life < 7 ? NAVY : BLUE);
  }
  for (int i = 0; i < STARS; i++) {
    const Mote *s = &g.star[i];
    if (!s->life || (s->life < 50 && s->life/5%2)) continue;
    int x = pk_round(s->x), y = pk_round(s->y) + pk_round(pk_sin((g.t+i*13)*.1f));
    pk_art(PK_ART(STAR),x-3,y-3,0);
    if ((g.t+i*13)%61 < 7) pk_art(PK_ART(TWINKLE),x+2,y-6,PK_FLASH(CREAM));
  }
  pk_bits_draw(0,0);
  for (int i = 0; i < POPS; i++) {
    const Pop *n = &g.pops[i];
    if (!n->age) continue;
    if (n->age < 6 && n->color == CREAM)
      pk_art(PK_ART(POP),n->x-5,n->y-5,n->age%2 ? 0 : PK_FLASH(CREAM));
    int val = n->value, w = val >= 100 ? 11 : val >= 10 || val < 0 ? 7 : 3;
    int x = (int)pk_clamp(n->x-w/2,4,PK_W-w-4), y = (int)pk_maxf(15,n->y-9-n->age/2);
    pk_box(x-1,y-1,w+2,7,LCD5);
    if (val < 0) { pk_box(x,y+2,3,1,n->color); val = -val; }
    small_num(x+w-3,y,val,n->color);
  }
  multiplier();
  for (int i = 0; i < FOES; i++) if (g.foes[i].kind) enemy(&g.foes[i],i);
  for (int i = 0; i < SHOTS; i++) {
    const Mote *s = &g.shot[i];
    if (s->life) {
      pk_line(pk_round(s->x-3*s->vx),pk_round(s->y-3*s->vy),pk_round(s->x),pk_round(s->y),BLUE);
      pk_line(pk_round(s->x-s->vx),pk_round(s->y-s->vy),pk_round(s->x),pk_round(s->y),AQUA);
      pk_art_mid(PK_ART(BOLT),s->x,s->y,0);
    }
  }
  ship();
  pk_hud(g.lives,3,-1);
  pk_key(34,0,PK_B,0);
  pk_sign(45,2,'x',LCD4);
  pk_num(52,2,g.rings,LCD5);
  pk_box(67,3,26,5,LCD5);
  pk_box(68,4,24,3,LCD3);
  pk_box(68,4,(pk.score % 1500)*24/1500,3,AQUA);
  if (g.foes[0].kind) {
    pk_frame(107,2,40,7,LCD5);
    pk_box(109,4,(36*g.foes[0].hp+g.bossHP-1)/g.bossHP,3,PLUM);
  }
}

// The demo revisits its choice about six times a second. Chase a star, skirt nearby
// enemies, and steer back across the middle once the lane is clear.
static void bot(PkPad *p) {
  if (pk.frame % 10 == 0) {
    PkPad move = {0};
    float best = 1e6f, dx = 96 + 48*pk_cos(g.t*.018f) - g.x, dy = 55 + 21*pk_sin(g.t*.031f) - g.y;
    for (int i = 0; i < STARS; i++) {
      const Mote *s = &g.star[i];
      if (!s->life) continue;
      float d = range2(s->x,s->y);
      if (d < best && s->y < 105) {
        best = d;
        dx = s->x - g.x;
        dy = s->y - g.y;
      }
    }
    float v = pk_maxf(16,pk_sqrt(sq(dx,dy)));
    dx /= v;
    dy /= v;
    best = 1e6f;
    for (int i = 0; i < FOES; i++) {
      const Foe *e = &g.foes[i];
      if (!e->kind || e->x < 0 || e->x >= PK_W || e->y < PK_HUD || e->y >= PK_H) continue;
      float x = e->x-g.x, y = e->y-g.y, d = pk_maxf(pk_sqrt(sq(x,y)),1);
      if (e->kind != SPIT && d < best) {
        best = d;
        move.rx = .7f*x/d;
        move.ry = .7f*y/d;
      }
      float edge = d-radius(e->kind);
      if (edge < 31) {
        dx -= (31-edge)*x/(d*13);
        dy -= (31-edge)*y/(d*13);
      }
      if (edge < 9 && !g.safe && g.rings) move.keys |= PK_B;
    }
    if (g.x < 27) dx += .8f;
    if (g.x > 165) dx -= .8f;
    if (g.y < 32) dy += .8f;
    if (g.y > 84) dy -= .9f;
    v = .55f / pk_maxf(1,pk_sqrt(sq(dx,dy)));
    move.lx = dx*v;
    move.ly = dy*v;
    g.pilot = move;
  }
  *p = g.pilot;
}

const PkGame pk_star_swarm = {
  "star-swarm", "STAR SWARM", "Fly with the left stick, fire with the right", PK_GAMEPAD,
  .start = start, .step = step, .draw = draw, .bot = bot, .sticks = 1
};
