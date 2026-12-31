// GONE FISHING. A float, two little knocks, then a tug of war.
#include "../pocket.h"

static const char *const HAT[] = {
  "...........................55......",
  ".............555555555....5wg5.....",
  "..........555wwyyyyyyy55.5gg5......",
  "....5555.5wwyyyyyyoyyyyo5gg5.555...",
  "...5sooo5wyysyoyyyyyoyyyo55oossk5..",
  "..5soooookyyyyyyyoyyyyyyy5ooookkk5.",
  "..5ookkko5yyyyoyyyyyyoyyo5okskkok5.",
  "..5okssk5abbbbbbbbbbbnnnnn5ksskok5.",
  "..5okkk5nnnnnnnnnnnnnnnnnnn5kkko5..",
  "...5555wwyyyyyyyoyyyyyyyyyyo5555...",
  "..55wwyyyyoyyoyyyyyyoyyyoyyyyo55...",
  ".5wyyyyyoyyyyyyyyoyyyyyyyyyyyyyo5..",
  "..55oyyyoyoyoooooooyoyoyoooooo55...",
  "....55555555555555555555555555....." };
static const char *const FACE[] = {
  "...5kkkkkkkkkkkkkkkkkkkk5...",
  "..5koooooooooooooooooookk5..",
  "..5ossoooooooooooooooooook5.",
  ".5ossooooooooooooooooooook5.",
  ".5osooooooooooooooooooooook5",
  ".5oooooooooooowwwwwwooooook5",
  ".5ooossooooowww5555wwwossok5",
  ".5koossoooowwww5555wwwwsook5",
  "..5kooooooowwwww55wwwwwook5.",
  "...5kkooooowwwwwwwwwwwwok5..",
  "....55kkkooswwwwwwwwwsk55...",
  "......55kkkksssssssskk5.....",
  "........55555555555555......" };
static const char *const COAT[] = {
  "...55555555555555555....",
  "..5rooorrrrrrrrrrrrd5...",
  "..5rrrroorrrrrrrrrdd5...",
  ".5okdddddddddddddd55....",
  "5sook5ab5swwww5ab5ok5...",
  "5ooook5b5wwwww5bb5ook5..",
  "5kooook5bybbbbbyb5kkk5..",
  ".5kkko5bbbbbbbbbb5555...",
  "..5555nbbbbbbbbbbn5.....",
  "....5nnnnnnnnnnnnnn5...." };
static const char *const TIE[] = {
  "55555....555.",
  ".5rrr5555rr5.",
  "..5rrrrrrrd5.",
  ".5rrdddddd5..",
  "5555...5dr5..",
  "........5d5..",
  ".........55.." };
static const char *const TIE_UP[] = {
  "....555......",
  ".555rrr55555.",
  "5rrrrrrrrrr5.",
  ".5rddddddd5..",
  "5d5....5dd5..",
  "55......555.." };
static const char *const ARM[] = {
  "..........55555..",
  ".........5ssooo5.",
  "........5soooook5",
  ".......5ooooookk5",
  "......5sooooook5.",
  ".....5soookkkk5..",
  "....5soooook55...",
  "...5soooook5.....",
  "..5soooook5......",
  ".5ooooook5.......",
  "5ooooook5........",
  "5kooook5.........",
  ".5kkk55..........",
  "..555............" };
static const char *const PAW[] = {
  "..5555..",".5ssoo5.","5sooooo5","5oookoo5","5kkkook5",".5kkkk5.","..5555.." };
static const char *const SKIFF[] = {
  "......................................................5555555",
  "5555555555......................................555555wwwww55",
  "5wwwwwwwww55555555555555555555555555555555555555wwwwyyyyo55..",
  ".5yyyyyyyywwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwyyyyyooooo5....",
  ".5oooooooyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyooooookk5.....",
  "..5kkskkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkskkk55......",
  "..5ks5kooooooooookkoooooooookkkkkkoooooooooooooook5k5........",
  "...5kkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkk5.........",
  "....5kkoookkkkkkkkkkkkoooooooookkkkkkkkkkoookkkk555..........",
  ".....55kkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkk555.............",
  ".......55555555555555555555555555555555555555................" };
static const char *const OAR[] = {
  "..............55",
  ".............5s5",
  "...........55o5.",
  ".........55o55..",
  ".......55o55....",
  "....555o55......",
  "..55syo5........",
  ".5syoo5.........",
  "5syok5..........",
  ".5kk5...........",
  "..55............" };
static const char *const REEL[] = {
  "..555..",".5ww05.","5w33205","5035345","5233345",".54445.","..555.." };
static const char *const FLOAT[] = {
  "....5....","...5y5...","...5o5...","..55555..",".5wyyyy5.","5wyyoooo5",
  "5yoooooo5","5wwwwwww5",".50www05.","..55555.." };
static const char *const HOOK[] = {
  ".555....","5wy5....","5yo5....",".555..5.",".5w5.5w5",".5w5.5w5","..5www5.","...555.." };
static const char *const MEDAL[] = {
  ".555.555.",".5ab5ab5.","..5bbb5..",".5555555.","5yywwwyo5","5ywoowyo5",
  "5wyoyoyo5","5yyoooyo5",".5yyyyy5.","..55555.." };

// All mouths point left. Each tail beats separately from its body.
static const char *const SARDINE[] = {
  ".....555......",
  "..555aba55..55",
  ".5wwwaaaaa55a5",
  "5w5waabbbbbn5.",
  "5wwwwwwaaa55b5",
  ".55wwwww55..55",
  "...55555......" };
static const char *const SUNFISH[] = {
  "......55555......",
  ".....5yyoyo5.....",
  "...55yyyooo55..5.",
  "..5wwyyoyyyo555y5",
  ".5wyyoyyoyyoo5oo5",
  "5ww55yoyyokyook5.",
  "5yw55yooyyoyooo5.",
  "5oyyyyooyyoo55yo5",
  ".5kwwyyyyok5..5o5",
  "..55wwsso55....55",
  "....55555........" };
static const char *const TROUT[] = {
  ".........5555.........",
  "....55555aaa5555....55",
  "..55wwwaaaaaaaba55.5a5",
  ".5waaa5aababbbaaba5ab5",
  "5ww55aaaaa5aabbbbbbb5.",
  "5aw55wwpppppppppbbb5..",
  ".5aaappppwwwwaabb55b5.",
  "5wwwwwwwaabwwww55..5b5",
  ".555wwwww5b5555.....55",
  "....5555555..........." };
static const char *const PERCH[] = {
  "..........55.55........",
  ".......555gy5g5.5......",
  "......5ygygygy55g5.....",
  "....55yygyyyyyggg55..55",
  "..55wwgggyyggyygggg55y5",
  ".5wwyy4ggyy4ggy4gggggy5",
  "5wy55w44ggy44gg44ggyg5.",
  "5yy55y44yygg4ygg4ggg5..",
  ".5ywwygyyyyg4yyg4gggy5.",
  "5yywwyyyyyyggyyy455gy5.",
  ".55wwwwgoywwww55...555.",
  "...555ww5o5555.........",
  "......55555............" };
static const char *const KOI[] = {
  "..............000.............",
  "..........0000ww00.........00.",
  ".......000wwwwwww000......0w0.",
  "....000wwyyyoowwwwww00...0wy0.",
  "...0wwwwyyooyoowwoowww000wyo0.",
  "..0wyyooyooyooowooyowwwwwyo0..",
  ".0wywwwwwooowwwoooyyowwwwyo0..",
  ".0ow55wwwwwwwawwoooowwaaay0...",
  "0yww55wwwwwaabwwwwwaaabnbyo0..",
  ".0wwwwaawwaabnawwwaaa00..0yo0.",
  "0www0wwawwwabnwaaaa00.....0wo0",
  ".000.000wwwaa00a000........000",
  ".0..0...00000..0..............",
  "0...0........................." };
static const char *const CATFISH[] = {
  "....................00.....................",
  "...................0ba00...................",
  "..................0bbbn0...............00..",
  "...........0000000bbnnn0000...........0ab0.",
  ".......0000aaaabbbbbbbbbbbb0000......0abb0.",
  ".....00aabbbbbbybnbbbbbnnnbbbbb00...0abbn0.",
  "....0abbbbbbbyyybbbnnnnnnnnnnnnnb000abnn0..",
  "...0bbbbbbbnnynyybnnnnnnnbbnnnnnnbbbnnn0...",
  "..0bbnnnnnyyynnnnnnbbbnnbbbbbnnnnnnnnn0....",
  "..0nnnwwnnbyyynnnnbaaaaabnnnnnnnnnnnn0.....",
  ".0nnny55wwnnnnnnnaaabbnnnnnnnnaannnnnn0....",
  "0abnnw55ywnnnnnnaaabnnnnnnaaaaaa000nnnn0...",
  ".00nnnwwwbnnaaaaaabnnnaaaaaaa000...0nnnn0..",
  "0ww000nnnnaaaawww0nnbaaaa0000.......0bnn0..",
  ".0wwwwwwwwwwwwwaa0bn00000............0bn0..",
  "..000wwwwwwaaaa00.00..................00...",
  ".....0000000000............................" };

enum { KINDS = 6, GIANT = 5, SURFACE = 65, LIMIT = 100 * PK_FPS };
typedef struct {
  int kind, dir, cm, half, away;
  float x, y, base, speed, phase;
} Fish;
typedef enum { READY, CAST, SINK, NIBBLE, BITE, REELING, LANDED, LOST } Mode;
typedef struct {
  Mode mode;
  int age, pause, buffer, safe, held, casts, catch, seen, fresh, streak;
  int beat, fight, dir, rest, slack, warning, gain, chase, still, sweep;
  float power, tilt, x, y, cork, cast_x, depth, effort, tension, distance;
  Fish fish[KINDS];
} Lake;
static Lake g;

static PkArt species(int i) {
  const PkArt fish[] = {PK_ART(SARDINE), PK_ART(SUNFISH), PK_ART(TROUT),
                        PK_ART(PERCH), PK_ART(KOI), PK_ART(CATFISH)};
  return fish[i];
}

static int stage(void) {
  return (pk.frame >= 20 * PK_FPS) + (pk.frame >= 45 * PK_FPS) + (pk.frame >= 80 * PK_FPS);
}

static void stock(int i, float x, int dir) {
  const int sizes[] = {17, 26, 39, 55, 83, 139};
  const int levels[] = {78, 81, 96, 100, 118, 122};
  const float speeds[] = {.32f,.24f,.37f,.27f,.21f,.16f};
  Fish *f = &g.fish[i];
  *f = (Fish){.kind=i, .dir=dir, .half=pk_art_w(species(i))/2, .cm=pk_range(sizes[i], sizes[i] * 5 / 4),
              .x=x, .base=levels[i], .y=levels[i], .speed=speeds[i], .phase=pk_unit()*6};
  if (stage()==3) f->cm += f->cm/5;
}

static void start(void) {
  g = (Lake){.catch=-1, .chase=-1};
  stock(0, 125, -1);
  stock(1, 43, -1);
  stock(2, 52, 1);
  stock(3, -15, 1);
  stock(4, 87, -1);
  stock(5, pk.w+21, -1);
  g.fish[3].away = 20*PK_FPS;
  g.fish[5].away = 45*PK_FPS;
}

static void change(Mode mode) { g.mode = mode; g.age = 0; }
static void splash(float x, int n) { pk_burst(x, SURFACE, n, 1.4f, CREAM, LCD0); }

static void swim(void) {
  for (int i = 0; i < KINDS; ++i) {
    Fish *f = &g.fish[i];
    if (f->away) {
      if (pk.frame < f->away) continue;
      f->away = 0;
      f->dir = g.fish[i^1].x > pk.w/2 ? 1 : -1;
      f->x = f->dir > 0 ? -f->half : pk.w+f->half;
      pk_puff(f->dir>0 ? 5 : pk.w-6,f->base,6,LCD1);
    }
    if (g.catch == i || g.chase == i) continue;
    f->phase += .032f + .002f * i;
    f->y = pk_toward(f->y, f->base + 2.1f * pk_sin(f->phase), .55f);
    if (f->x <= f->half+2) f->dir = 1;
    if (f->x >= pk.w-f->half-2) f->dir = -1;
    Fish *other = &g.fish[i^1];
    float gap = other->x - f->x;
    if (!other->away && !(g.mode==LANDED && g.catch==(i^1))
        && pk_absf(f->y-other->y) < 14 && pk_absf(gap) < f->half+other->half+7
        && f->x>f->half+3 && f->x<pk.w-f->half-3) f->dir = gap>0 ? -1 : 1;
    float speed = f->speed * (1 + .08f * stage() + .34f * pk_cos(f->phase));
    if (f->x<f->half || f->x>pk.w-f->half) speed += .56f;
    // Scatter just ahead of a hooked fish coming up through the shoal.
    if (g.mode == REELING) {
      Fish *hooked = &g.fish[g.catch];
      if (pk_absf(f->x-hooked->x) < f->half+hooked->half+9 && pk_absf(f->y-hooked->y)<19) {
        f->dir = f->x < hooked->x ? -1 : 1;
        speed = 1.17f;
        if (f->x < f->half+1 || f->x > pk.w-f->half-1) speed = 0;
      }
    }
    f->x += f->dir * speed;
  }
}

static void cast(void) {
  change(CAST);
  g.casts++;
  g.buffer = 0;
  g.cast_x = pk_clamp(53 + 49*g.power, 68, pk.w-7);
  g.warning = g.gain = g.fight = 0;
  g.cork = 62;
  pk_sound(S_WHOOSH);
  pk_buzz(PK_LIGHT);
}

static void nibble(void) {
  pk_sound(S_TICK);
  pk_puff(g.x,g.y,3,LCD0);
}

static float mouth(const Fish *f) {
  return f->x + f->dir * (f->half-1);
}

static void sink(void) {
  g.x = pk_clamp(g.x + g.tilt*1.18f, 7, pk.w-8);
  g.cork = pk_toward(g.cork, pk_maxf(68, g.x), .84f);
  int stopped = (g.held && g.y >= SURFACE+11) || g.y >= pk.h-22;
  if (!stopped) g.y += .41f;
  // Sweep the bait past the little ones, then level the phone to let a fish close in.
  g.chase = -1;
  if (!stopped && pk_absf(g.tilt) > .33f) g.sweep = 7;
  if (g.sweep || g.y<SURFACE+10) {
    if (g.sweep) --g.sweep;
    g.still = 0;
    return;
  }
  g.still = stopped ? g.still+1 : 0;
  float reach = stopped ? 28+g.still*1.6f : 11;
  int which = -1;
  float best = 300;
  for (int i = 0; i < KINDS; ++i) {
    Fish *f = &g.fish[i];
    float dx = pk_absf(g.x - f->x), dy = pk_absf(g.y - f->y);
    float band = g.still > 40 ? 14 : stopped ? 11 : 7;
    if (f->away || dx > reach + f->half || pk_absf(g.y-f->base) > band) continue;
    if (dy*3+dx < best) { best = dy*3+dx; which = i; }
  }
  if (which < 0) return;
  g.chase = which;
  Fish *f = &g.fish[which];
  f->dir = g.x < 2*f->half+3 ? -1 : g.x > pk.w-2*f->half-3 ? 1 : g.x < f->x ? -1 : 1;
  f->x = pk_toward(f->x, g.x - f->dir*f->half, 1.21f);
  f->y = pk_toward(f->y, g.y, .62f);
  if (pk_absf(mouth(f)-g.x) > 4 || pk_absf(g.y-f->y)>2) return;
  g.catch = which;
  g.chase = -1;
  f->x = g.x - f->dir*(f->half-1);
  f->y = g.y;
  g.beat = pk_range(21,25) - 2*stage();
  change(NIBBLE);
  nibble();
}

static void strike(void) {
  const int effort[] = {45, 69, 109, 145, 218, 354};
  g.buffer = 0;
  g.depth = g.y;
  g.effort = effort[g.catch];
  g.distance = g.effort;
  g.rest = g.catch == 0 ? 65 : 34;
  g.fight = g.slack = g.warning = g.gain = 0;
  g.tension = 10;
  g.pause = 3;
  change(REELING);
  pk_sound(S_HIT);
  pk_buzz(PK_MEDIUM);
  pk_burst(g.x,g.y,8,1,CREAM,AQUA);
}

static void lose(void) {
  Fish *f = &g.fish[g.catch];
  f->dir = f->x < pk.w/2 ? 1 : -1;
  g.streak = 0;
  g.pause = 3;
  g.safe = 120;
  change(LOST);
  pk_sound(S_HURT);
  pk_buzz(PK_MEDIUM);
  pk_burst(g.x,g.y,10,1.1f,LCD0,CREAM);
}

static void land(void) {
  Fish *f = &g.fish[g.catch];
  g.x = f->x;
  g.fresh = !(g.seen & (1<<g.catch));
  g.seen |= 1<<g.catch;
  ++g.streak;
  pk_add(f->cm);
  change(LANDED);
  g.pause = 3;
  splash(g.x,16);
  pk_sound(g.fresh ? S_GEM : S_COIN);
  pk_buzz(PK_HEAVY);
}

static void reel(void) {
  Fish *f = &g.fish[g.catch];
  if (g.rest) {
    if (g.rest == 19) g.dir = f->x < 55 ? 1 : f->x > pk.w-50 ? -1 : pk_chance(.5f) ? 1 : -1;
    if (!--g.rest) {
      f->dir = g.dir;
      g.fight = pk_range(19,28) + 3*g.catch;
      pk_buzz(PK_LIGHT);
      pk_burst(g.x,g.y,4,.7f,LCD0,AQUA);
    }
  } else if (!--g.fight) g.rest = pk_range(48,67) - stage()*5;
  float counter = g.fight ? -g.tilt*g.dir : 0;
  float load = .68f + .089f*g.catch + .043f*stage() + (g.fight ? .53f - .44f*counter : 0);
  if (g.held) {
    g.slack = 0;
    // Even a hard run leaves time to react once the bar turns red.
    g.tension += g.tension>=76 ? pk_minf(1.19f,load) : load;
    g.distance -= 1 + .05f*pk_minf(4,g.streak) + .37f*counter;
    if (g.age % 14 == 3) pk_sound(S_MOVE);
    if (g.tension >= 76 && !g.warning) { g.warning = 1; pk_sound(S_HIT); pk_buzz(PK_LIGHT); }
    if (g.tension >= 105 && !g.safe) { lose(); return; }
  } else {
    // Feathering the brake just inside the red gives a free pull.
    if (g.warning == 1) {
      g.distance -= 8;
      g.gain = 18;
      g.warning = 2;
      pk_puff(g.x,g.y,5,CREAM);
      pk_sound(S_BOUNCE);
    }
    ++g.slack;
    if (g.slack == 105) { pk_sound(S_TICK); pk_buzz(PK_LIGHT); }
    if (g.slack >= 180) { lose(); return; }
    g.tension = pk_maxf(0,g.tension - 1.84f);
    if (g.tension < 65) g.warning = 0;
    g.distance = pk_minf(g.effort,g.distance+(g.fight ? .36f-.18f*counter : .13f));
  }
  float ratio = pk_clamp(g.distance / g.effort, 0, 1);
  f->x += (g.fight ? (.71f-.29f*counter)*g.dir : 0) + (75-f->x)*.026f*(1-ratio);
  f->x = pk_clamp(f->x, f->half+2, pk.w-f->half-2);
  g.x = mouth(f);
  g.y = pk_mix(SURFACE+4, g.depth, ratio) + (g.fight ? 1.6f*pk_sin(.43f*g.age) : 0);
  g.cork = pk_toward(g.cork, pk_maxf(67,g.x), 1);
  f->y = g.y;
  if (g.gain) --g.gain;
  if (g.distance <= 0) land();
}

static void step(const PkPad *in) {
  g.held = !!(in->keys & PK_A);
  float axis = pk_clamp((pk_absf(in->tilt_x)-.065f)/.575f,0,1);
  g.tilt = pk_mix(g.tilt, in->tilt_x < 0 ? -axis : axis, .25f);
  if (g.buffer) --g.buffer;
  if ((in->pressed & PK_A) || in->swing > 0 || (pk.frame == 0 && g.held)) {
    g.buffer = 6;
    g.power = in->swing > 0 ? in->swing : 1;
  }
  if (g.safe) --g.safe;
  // At dusk the last shoal feeds. Only the largest of each kind are biting.
  if (pk.frame == 80*PK_FPS) {
    for (int i=0; i<KINDS; ++i) if (i!=g.catch) {
      g.fish[i].cm += g.fish[i].cm/5;
      pk_puff(g.fish[i].x,g.fish[i].y,3,GOLD);
    }
    pk_sound(S_POWER);
  }
  if (g.pause) --g.pause;
  else {
    pk_bits_step();
    swim();
    ++g.age;
    Fish *f = g.catch >= 0 ? &g.fish[g.catch] : 0;
    switch (g.mode) {
      case READY:
        if (g.buffer) cast();
        break;
      case CAST:
        if (g.age == 30) {
          g.cork = g.x = g.cast_x;
          g.y = SURFACE+4;
          g.still = g.sweep = 0;
          splash(g.cork,9);
          pk_sound(S_SPLASH);
          change(SINK);
        }
        break;
      case SINK:
        sink();
        break;
      case NIBBLE:
        if (g.age == g.beat) nibble();
        f->x = g.x - f->dir*(f->half + (g.age%g.beat < 6 ? -1 : 2));
        if (g.age >= g.beat*2) {
          change(BITE);
          f->x += f->dir*3;
          pk_sound(S_SPLASH);
          pk_buzz(PK_HEAVY);
          splash(g.cork,8);
          if (g.buffer) strike();
        }
        break;
      case BITE:
        if (g.buffer) strike();
        else if (g.age == 30) lose();
        break;
      case REELING:
        reel();
        break;
      case LOST:
        f->x += f->dir*1.55f;
        f->y = pk_toward(f->y, f->base, 1.25f);
        if (g.age >= 27) {
          g.catch = -1;
          change(READY);
          if (g.buffer) cast();
        }
        break;
      case LANDED:
        if (g.age == 19) { pk_burst(42,26,8,.84f,GOLD,CREAM); pk_buzz(PK_LIGHT); }
        if (g.age >= 65 || (g.age >= 30 && g.buffer)) {
          int d = g.fish[g.catch^1].x > pk.w/2 ? 1 : -1;
          stock(g.catch, d>0 ? -4 : pk.w+4, d);
          g.catch = -1;
          change(READY);
          if (g.buffer) cast();
        }
        break;
    }
  }
  if (pk.frame+1 >= LIMIT) pk_over();
}

static const char *const CLOUD[] = {
  "...........wwwww...............",
  ".........wwwwwwwwww............",
  ".....wwwwwwwwwwwwwww...........",
  "....wwwwwwwwwwwwwwwwwwww.......",
  "..wwwwwwwwwwwwwwwwwwwwwww......",
  "wwwwwwwwwwwwwwwwwwwwwwwwwwwww..",
  "....000000000000000000000000000" };
static const char *const WISP[] = {
  "......wwww..............",
  "....wwwwwwwww...........",
  ".wwwwwwwwwwwwwwww.......",
  "wwwwwwwwwwwwwwwwwwwwww..",
  ".....0000000000000000000" };
static const char *const GROVE[] = {
  ".......3....................",
  ".......3...............3....",
  "..3...333..............3....",
  "..3....3......3...3...333...",
  ".333..333.....3...3....3....",
  "..3..33333...333.333..333...",
  ".333..333.....3...3..33333..",
  "33333333333..333.333..333.3.",
  "3333333333333333333333333333" };
static const char *const FIR[] = {
  ".....3.....",
  ".....4.....",
  "....344....",
  "....344....",
  "...33444...",
  "..3344444..",
  "....344....",
  "...33444...",
  "..3344444..",
  ".334444444.",
  "...34444...",
  "..3344444..",
  ".334444444.",
  "33444444444",
  "....444....",
  "....444...." };
static const char *const CRAGS[] = {
  ".................00...........................",
  "...............00000..........................",
  "..............0000002.........................",
  ".............000010002........0...............",
  "...........000101110002.....1002..............",
  ".........000111011110102..1000012.............",
  ".......000111111211111021001010102............",
  "......00111112112122111201111111122...........",
  ".....0111111211221222112211121121222..........",
  "...0111111112122222222122112212222222.........",
  ".01111111112212222222222212211222222222.......",
  "11111111112212222222222222212222222222222....." };
static const char *const BOOT[] = {
  ".2222222222.....",
  "235555555553....",
  "222333333333....",
  ".3444444455.....",
  ".2344433455.....",
  ".2344444455.....",
  ".2344433455.....",
  ".234444444533...",
  ".23444444432233.",
  ".334444444444453",
  "3544444444444453",
  "3555555555555553",
  "333333332333333." };
static const char *const BIKE[] = {
  ".......................22223.......",
  "......................23...3.......",
  "........22233.........3............",
  ".........553..........3............",
  "...........2..........3............",
  "...........3232222333333...........",
  "..........233........3.3...........",
  ".....333333.3.......3...3.3333.....",
  "...33....23..3.....3....33....33...",
  "..3.....2..3.3....3....3.3......3..",
  ".3.....2....3.3..3....3..3.......3.",
  ".3.....2....3.3.3.....3...3......3.",
  ".3....2223333333......3....3.....3.",
  ".3..........3..3......3..........3.",
  "..3........3...33......3........3..",
  "...33....33.............33....33...",
  ".....3333.................3333....." };
static const char *const STONE[] = {
  "....33333......",
  "..332233333....",
  ".32233334443...",
  ".333334444443..",
  "34444444555443.",
  "455555555555554" };
static const char *const WEED[] = {
  "....3........",
  "...33........",
  "...33.....3..",
  "...43....33..",
  "....43..33...",
  "3...43..34...",
  "33..43.34....",
  ".33.4..34..3.",
  "..344.34..33.",
  "...44.34.34..",
  "...3444.34...",
  "....34444....",
  ".....4444....",
  ".....544.....",
  "......5......" };

static const char *const GRASS[] = {
  ".........3.",
  "........33.",
  "....3...3..",
  "....33.33..",
  ".3..33.3...",
  ".33..343..3",
  "..33.343.33",
  "...3444433.",
  "....44433..",
  "....5444...",
  ".....55...." };
static const char *const REEDS[] = {
  "..............5....",
  ".............35....",
  ".........5...35....",
  "........35...35..4.",
  "........35...4...4.",
  ".....4..35...4..4..",
  ".....4...4...4..4..",
  "..4...4..4..4..4...",
  "...4..4..4..4..4.4.",
  "....4..4..4.4.4.4..",
  "..44444444444444444",
  "4443333333344444444",
  "..0044444444444444." };
static void glint(int x, int y, int c) {
  pk_box(x-1,y,3,1,c);
  pk_box(x,y-2,1,5,c);
}

// The bright strip of open sky narrows as the sun drops behind the ridge.
static void sky(void) {
  int t=pk.frame, sunset=t>=56*PK_FPS, night=stage()==3;
  int sun=99+t/218;
  int sy=36-pk_round(13*pk_sin(.000762f*t));
  pk_clear(night ? LCD3 : sunset ? LCD2 : LCD1);
  if (night) {
    int edge=32+(t-80*PK_FPS)/135;
    pk_box(0,edge,pk.w,53-edge,LCD2);
    pk_box(0,edge+7,pk.w,46-edge,GOLD);
    for (int i=0; i<13; ++i) {
      int x=(i*43+5)%pk.w, y=14+(i*11)%15;
      if ((i+t/16)%12==0) glint(x,y,CREAM);
      else pk_dot(x,y,LCD0);
    }
    pk_disc(111,29,7,CREAM);
    pk_disc(114,26,6,LCD3);
  } else {
    int edge=sunset ? 26+(t-56*PK_FPS)/160 : 34;
    pk_box(0,edge,pk.w,53-edge,sunset ? SKIN : LCD0);
    pk_disc(sun,sy,9,CREAM);
    pk_disc(sun,sy,8,GOLD);
    pk_box(sun-7,sy+3,15,1,CREAM);
    pk_box(sun-5,sy+6,10,1,CREAM);
  }
  for (int i=0; i<3; ++i) {
    int x=(t/(8+2*i)+i*66+31)%206-32;
    pk_art(i==1 ? PK_ART(WISP) : PK_ART(CLOUD),x,i==1 ? 25 : 15+i,
           sunset ? PK_FLASH(night ? LCD2 : LCD1) : 0);
  }
  // A snowcap, the far shore and two overlapping wooded points.
  pk_art(PK_ART(CRAGS),103,29,night ? PK_FLASH(LCD2) : 0);
  pk_box(104,41,41,11,LCD2);
  pk_box(102,42,4,8,LCD2);
  pk_box(100,43,4,7,LCD2);
  pk_box(98,44,4,6,LCD2);
  for (int x=0; x<pk.w; x+=2) {
    int far=43+pk_round(3*pk_sin(x*.08f)-2*pk_cos(x*.15f));
    pk_box(x,far,2,53-far,LCD2);
  }
  for (int i=0;i<6;i++) {
    const int bank[]={36,39,42,44,41,37};
    pk_art(PK_ART(GROVE),i*28-4,bank[i],i%2);
    pk_box(i*28-4,bank[i]+9,28,53-bank[i]-9,LCD3);
  }
  for (int i=0; i<9; i++) {
    const int pines[]={-4,3,10,17,123,130,137,145,152};
    const int top[]={30,34,36,39,39,36,34,29,32};
    pk_art(PK_ART(FIR),pines[i],top[i],i%2 ? PK_FLASH(LCD4) : 0);
    pk_box(pines[i],top[i]+13,11,41-top[i],LCD4);
  }
  if (!night) for (int i=0; i<3; ++i) {
    int x=pk.w+5-(t/5+30+10*i)%215;
    int y=16+(i==1 ? 3 : 0)+pk_round(pk_sin(t*.028f));
    int w=(t/10+i)%3-1;
    pk_line(x-3,y-1+w,x,y+1,LCD4);
    pk_line(x,y+1,x+3,y-1+w,LCD4);
  }
  pk_box(0,54,pk.w,SURFACE-54,night ? LCD3 : LCD1);
  pk_box(0,53,pk.w,2,LCD2);
  pk_box(0,53,54,1,LCD4);
  pk_box(119,53,41,1,LCD4);
  pk_box(126,55,34,1,night ? LCD4 : LCD2);
  for (int i=0; i<18; ++i) {
    int x=(i*37+t/11)%(pk.w+10)-10;
    pk_box(x,55+i%9,3+i%6,1,i%2 ? LCD2 : LCD0);
  }
  for (int i=0; i<5; ++i) {
    int x=(night ? 111 : sun)+pk_round(4*pk_sin(i*5+t*.06f));
    pk_box(x-7+i,55+i*2,13-i*2,1,night ? LCD1 : CREAM);
  }
}

static int bob(void) { return pk_round(.83f*pk_sin(pk.frame*.064f)); }

static void lake(void) {
  int t=pk.frame;
  pk_box(0,SURFACE,pk.w,pk.h-SURFACE,LCD2);
  for (int x=0; x<pk.w; x+=3) {
    int y=87+pk_round(1.4f*pk_sin(x*.10f+t*.013f)+pk_cos(x*.21f));
    pk_box(x,y,3,pk.h-y,LCD3);
    y=108+pk_round(3*pk_sin(x*.07f+2)+pk_cos(x*.16f));
    pk_box(x,y,3,pk.h-y,LCD4);
  }
  // Refraction breaks up the sunbeams just below the ripples.
  const int shafts[][3]={{3,8,8},{46,12,6},{65,9,12},{79,4,7},{116,15,9},{137,6,13}};
  for (int i=0; i<6; ++i) {
    int x=shafts[i][0]+pk_round(3*pk_sin(t*.025f+i));
    int h=shafts[i][2]+pk_round(2*pk_sin(t*.035f+i));
    for (int j=0; j<h; ++j) {
      int w=shafts[i][1]*(h-j)/h;
      pk_box(x-j/2,SURFACE+j,w,1,LCD1);
    }
  }
  pk_box(0,SURFACE,pk.w,1,CREAM);
  for (int i=0; i<11; ++i) {
    int x=i*16+pk_round(3*pk_sin(t*.066f+i));
    pk_box(x,SURFACE+1,6+i%4,1,LCD0);
    pk_box(x+5,SURFACE+3+i%4,4,1,LCD1);
  }
  // A narrow cast shadow stays under the hull as the boat bobs.
  pk_art(PK_ART(REEDS),pk.w-18,50+bob(),0);
  int ripple=pk_round(2*pk_sin(.063f*t));
  pk_box(9,64,43,2,LCD4);
  pk_box(12+ripple,66,36,1,LCD4);
  pk_box(17-ripple,67,33,1,LCD3);
  pk_box(25+ripple,68,16,1,LCD3);
  pk_box(0,pk.h-6,pk.w,6,LCD5);
  pk_art(PK_ART(BOOT),23,pk.h-18,0);
  pk_art(PK_ART(BIKE),96,pk.h-23,0);
  for (int i=0;i<10;++i) {
    const int rocks[] = {-2,9,34,42,67,77,87,110,129,151};
    pk_art(PK_ART(STONE),rocks[i],pk.h-7-i%3,i%2);
  }
  for (int i=0; i<8; ++i) {
    const int grass[] = {-6,3,14,42,68,78,124,146};
    int x=grass[i], y=pk.h-19-i%3*2;
    int flag=(i<4 ? PK_FLIP_X : 0);
    if (i%2==0) {
      pk_art(PK_ART(GRASS),x,pk.h-15,flag|PK_FLASH(LCD5));
    } else {
      int sway=pk_round(pk_sin(.036f*t+i));
      pk_art((PkArt){WEED,6},x+sway,y,flag);
      pk_art((PkArt){WEED+6,PK_ART(WEED).h-6},x,y+6,flag);
      pk_box(x+5,y+14,3,9,LCD5);
    }
  }
  for (int i=0; i<16; ++i) {
    int x=(i*43+33)%pk.w, y=pk.h-5+(i%3);
    pk_box(x,y,1+i%3,1,LCD4);
  }
  for (int i=0; i<13; ++i) {
    const int vents[]={9,28,29,31,52,65,69,85,90,112,116,138,154};
    int x=vents[i]+pk_round(2*pk_sin(.035f*t+i));
    int y=pk.h-19-(t/(5+i%3)+i*17)%56;
    int c=y>111 ? LCD3 : y>88 ? LCD2 : LCD1;
    if (i%3!=1) pk_dot(x,y,c-1);
    else { pk_ring(x,y,2,c); pk_dot(x-1,y-1,c-1); }
  }
}

static void fish_pic(int kind, int x, int y, int dir, int time) {
  const int tails[] = {3,3,4,4,5,8};
  PkArt a = species(kind);
  int flip = dir>0 ? PK_FLIP_X : 0;
  int w = pk_art_w(a), body = w-tails[kind];
  int left = x-w/2, top = y-a.h/2;
  int wave = time/8%4, bend = wave==1 ? 1 : wave==3 ? -1 : 0;
  // Give the deep fish a dark contour when they break into the light.
  int light = y < 91;
  for (int row=0; row<a.h; ++row) {
    char line[48];  // Up to 43 pixels and two row terminators.
    const char *b=line, *tail=line+body+1;
    for (int i=0; i<w; ++i) {
      char c=a.rows[row][i];
      line[i+(i>=body)] = light && c=='0' ? '5' : c;
    }
    line[body] = line[w+1] = 0;
    pk_art((PkArt){&b,1},left+(flip ? w-body : 0),top+row,flip);
    pk_art((PkArt){&tail,1},left+(flip ? 0 : body),top+row+bend,flip);
  }
  if (kind == GIANT) {
    int lip = x + 18*dir, c = light ? LCD5 : LCD0;
    pk_line(lip,y+3,lip+dir*6,y+1,c);
    pk_line(lip+dir*6,y+1,lip+dir*9,y+4+bend,c);
    pk_line(lip,y+4,lip+dir*5,y+7,c);
    pk_line(lip+dir*5,y+7,lip+dir*5,y+10+bend,c);
  }
}

static void face(int x, int y, int happy) {
  pk_art(PK_ART(FACE),x,y,0);
  for (int i=0; i<2; ++i) {
    int eye=x+9+12*i;
    if (happy) {
      pk_box(eye,y+3,2,1,LCD5);
      pk_dot(eye-1,y+4,LCD5); pk_dot(eye+2,y+4,LCD5);
    } else if (pk.frame%187 < 180 && g.mode != LOST) {
      pk_box(eye,y+2,2,4,LCD5);
      pk_dot(eye,y+2,CREAM);
    } else pk_box(eye-1,y+4,4,1,LCD5);
  }
  pk_box(x+16,y+8,2,1,CREAM);
  pk_box(x+15,y+9,4,1,LCD5);
  if (happy) {
    pk_box(x+15,y+10,4,1,LCD5);
    pk_box(x+16,y+10,2,1,PLUM);
    pk_dot(x+14,y+8,LCD5); pk_dot(x+19,y+8,LCD5);
  } else if (g.mode == BITE || g.mode == LOST) pk_box(x+16,y+10,2,1,LCD5);
  else {
    pk_dot(x+14,y+8,LCD5);
    pk_dot(x+19,y+8,LCD5);
  }
  if (g.mode==REELING && g.held) {
    pk_line(x+7,y+1,x+10,y+2,LCD5);
    pk_line(x+20,y+2,x+23,y+1,LCD5);
  }
}

static void rod(int x, int y, int tx, int ty) {
  int mx = (x+tx)/2, my = (y+ty)/2-5;
  int bx = (mx+tx)/2, by = (my+ty)/2-3;
  pk_line(x-4,y+4,mx,my,LCD5);
  pk_line(x-3,y+5,mx+1,my+1,LCD5);
  pk_line(mx,my,bx,by,LCD5);
  pk_line(mx,my+1,bx,by+1,LCD5);
  pk_line(x,y,mx,my,ORANGE);
  pk_line(bx,by,tx,ty,LCD5);
  pk_box(mx,my,2,2,LCD5);
  pk_ring(tx,ty,1,LCD5);
}

static void bear(int tipx,int tipy) {
  int t=pk.frame, y=22+bob(), happy=g.mode==LANDED;
  int pull=g.mode==REELING && g.held;
  int lean=happy ? -1 : pull ? -2 : g.mode==CAST && g.age<18 ? 2 : 0;
  int head=y+((g.pause || g.mode==LOST) ? 2 : 0)+(t%100>65) - happy;
  int x=17+lean, hand=45+lean;
  pk_art(t/15%2 ? PK_ART(TIE) : PK_ART(TIE_UP),10,y+24,0);
  pk_art(PK_ART(COAT),20,y+24,0);
  if (happy) pk_art(PK_ART(ARM),39,y+15,0);
  face(x,head+13,happy);
  pk_art(PK_ART(HAT),x-3,head,0);
  if (!happy) {
    int hy=y+28-(pull ? 3 : 0);
    rod(hand,hy,tipx,tipy);
    pk_box(hand+1,hy-1,4,2,LCD5);
    pk_art(PK_ART(REEL),hand+2,hy-2,0);
    int a=pull ? (t/4)%4 : 0;
    pk_art(PK_ART(PAW),hand-5+(a==1)-(a==3),hy-2+(a==2)-(a==0),0);
  } else pk_art(PK_ART(PAW),47,y+15,0);
  pk_art(PK_ART(SKIFF),3,SURFACE-11+bob(),0);
  pk_art(PK_ART(OAR),8,SURFACE-13+bob(),0);
  for (int i=0; i<4; ++i) {
    int xx = 9+13*i+pk_round(pk_sin(t*.059f+i)*2);
    pk_box(xx,SURFACE-1+bob(),8,1,CREAM);
  }
}

static const char *const TILT[] = {
  ".....5555...........",
  "....5ww00555........",
  "....5w555505........",
  "...505aaa55....55...",
  "...505aab55....5y5..",
  "..505aabb5...555yy5.",
  "..505bbb55...5wyyyy5",
  ".50555555....555yy5.",
  ".500oo005......5y5..",
  ".550yyy5.......55...",
  "...55005............",
  ".....55............." };

static void gear(int tx, int ty) {
  int x=tx+3+pk_round(2*pk_sin(.05f*pk.frame)), y=ty+12;
  if (g.mode==CAST) {
    float p = g.age/30.f;
    x = pk_round(pk_mix(67,g.cast_x,p));
    y = pk_round(37 + 26*p - 26*4*p*(1-p));
  } else if (g.mode==LOST) {
    // The parted line flicks back to the rod.
    int len = pk_round(pk_maxf(0,20-g.age)*.6f);
    pk_line(tx,ty,tx+len/2,ty+len,LCD5);
    return;
  } else if (g.mode==LANDED) return;
  else if (g.mode!=READY) {
    x=pk_round(g.cork);
    y=SURFACE-3+bob();
    if (g.mode==NIBBLE) {
      int tap=g.age%g.beat;
      if (tap<6) y+=3;
      if (tap<12) {
        pk_box(x-8-tap/2,SURFACE-1,4,1,CREAM);
        pk_box(x+5+tap/2,SURFACE-1,4,1,CREAM);
        pk_line(x-6-tap/4,55,x-4-tap/4,57,CREAM);
        pk_line(x+6+tap/4,55,x+4+tap/4,57,CREAM);
      }
    }
    if (g.mode==BITE) y+=9;
    if (g.mode==REELING) y+=2;
    int end=pk_round(g.y)+(g.catch==GIANT ? 3 : 0);
    pk_line(x,y,pk_round(g.x),end,g.warning ? RED : CREAM);
    if (g.mode==SINK || g.mode==NIBBLE) pk_art_mid(PK_ART(HOOK),g.x,g.y,0);
  }
  int mx=(x+tx)/2, my=(y+ty)/2+(g.mode==REELING ? 0 : 3);
  pk_line(tx,ty,mx,my,LCD5); pk_line(mx,my,x,y,LCD5);
  if (g.mode!=READY && g.mode!=CAST) {
    int spread=pk.frame/6%5;
    pk_box(x-7-spread,SURFACE-1,3,1,CREAM);
    pk_box(x+5+spread,SURFACE-1,3,1,CREAM);
  }
  pk_art_mid(PK_ART(FLOAT),x,y,0);
  if (g.mode==READY) {
    pk_art_mid(PK_ART(HOOK),x,y+8,0);
    pk_key(x+10,y-6+bob(),PK_A,0);
  }
}

static void bite_prompt(void) {
  int x=pk_clamp(g.cork,76,pk.w-13);
  int y=43-(g.age<5 ? 3 : 0);
  pk_box(x-10,y+2,22,11,LCD5);
  pk_box(x-8,y,18,15,LCD5);
  pk_box(x-2,y+15,5,1,LCD5);
  pk_box(x-1,y+16,3,1,LCD5);
  pk_dot(x,y+17,LCD5);
  pk_sign(x-8,y+4,'!',GOLD);
  pk_key(x-1,y+2,PK_A,0);
}

static void meter(void) {
  int x=pk.w-69, y=15;
  pk_frame(x-1,y-1,64,9,LCD5);
  pk_box(x,y,62,7,CREAM);
  pk_box(x+1,y+1,60,5,LCD4);
  int width=pk_round(pk_clamp(g.tension,0,105)*60/105);
  int c=g.warning ? RED : g.tension>=55 ? GOLD : LEAF;
  pk_box(x+1,y+1,width,5,c);
  pk_box(x+1,y+1,width,1,g.warning ? ORANGE : LCD0);
  pk_box(x+44,y,1,7,RED);
  if (g.warning) {
    pk_box(x-14,y-2,10,11,WINE);
    pk_sign(x-11,y,'!',CREAM);
  } else pk_key(x-13,y-2,PK_A,g.held);
  if (g.gain) glint(x+44,y+6+(18-g.gain)/3,GOLD);
  if (g.slack>=105) {
    pk_box(x-15,y-2,13,12,WINE);
    pk_key(x-13,y-2,PK_A,0);
    pk_box(x+1,y+2,(180-g.slack)*60/75,3,RED);
  } else if (g.fight || (g.rest<=18 && g.catch!=0)) {
    int cx=pk_clamp(g.cork,83,pk.w-15);
    pk_art_mid(PK_ART(TILT),cx,47,g.dir>0 ? PK_FLIP_X : 0);
    if (g.tilt*g.dir<-.25f) glint(cx-8*g.dir,41,GOLD);
  }
}

static void trophy(void) {
  int t=g.age, w=g.fish[g.catch].half, h=species(g.catch).h/2;
  float p=pk_minf(1,t/20.f);
  int x=pk_round(pk_mix(g.x,47+w,p));
  int y=pk_round(pk_mix(SURFACE,34+bob(),p)-54*p*(1-p));
  fish_pic(g.catch,x,y,1,pk.frame);
  if (t<20) return;
  pk_art(PK_ART(PAW),47,37+bob(),0);
  int v=g.fish[g.catch].cm, top=31-pk_round(pk_minf(11,(t-20)*.48f));
  int plus=g.catch==GIANT ? 98 : 86;
  int center=plus+(v>=100 ? 25 : 19);
  for (int i=-1; i<=1; ++i) for (int j=-1; j<=1; ++j) {
    pk_num_big(center+i,top+j,v,LCD5,2);
    pk_sign(plus+i,top+3+j,'+',LCD5);
  }
  pk_sign(plus,top+3,'+',GOLD);
  pk_num_big(center,top,v,CREAM,2);
  if (g.fresh) pk_art(PK_ART(MEDAL),center+(v>=100 ? 21 : 15),top+1,0);
  glint(x+2,y-h-4+t/9%3,GOLD);
  glint(x+w-1,y-h-2+t/9%3,CREAM);
}

static const char *const BADGE[] = {
  "..4444...4",
  ".4wyoy4.44",
  "4y4yyy44y4",
  ".4yooo4.44",
  "..4444...4" };

static void draw(void) {
  sky();
  lake();
  for (int i=0; i<KINDS; ++i) {
    const Fish *f=&g.fish[i];
    if (f->away || i==g.catch) continue;
    int x=pk_round(f->x), y=pk_round(f->y);
    fish_pic(i,x,y,f->dir,pk.frame+i*13);
    if (stage()==3 && (pk.frame+i*27)%151<16) glint(x+f->dir*3,y-species(i).h/2-2,GOLD);
  }
  int tx=72, ty=30+bob();
  if (g.mode==REELING) { tx=62; ty=(g.held ? 22 : 29)+pk_round(.1f*g.tension); }
  if (g.mode==CAST) { tx=60+pk_round(19*pk_sin(g.age*.085f)); ty=18+g.age; }
  bear(tx,ty);
  gear(tx,ty);
  if (g.catch>=0 && g.mode!=LANDED) {
    const Fish *f=&g.fish[g.catch];
    fish_pic(g.catch,pk_round(f->x),pk_round(f->y),f->dir,pk.frame*(1+!!g.fight));
  }
  if (g.mode==LANDED) trophy();
  pk_bits_draw(0,0);
  if (g.mode==REELING) meter();
  if (g.mode==BITE) bite_prompt();
  pk_hud(0,0,(LIMIT-pk.frame+59)/60);
  for (int i=0; i<KINDS; ++i) {
    int x=pk.w/2-40+i*12;
    int filled=g.seen & (1<<i);
    pk_art(PK_ART(BADGE),x,3,filled ? 0 : PK_FLASH(LCD2));
    if (!filled) pk_dot(x+2,5,LCD1);
  }
  if (g.streak>1) { pk_sign(113,2,'x',LCD4); pk_num(119,2,g.streak,LCD4); }
}

static const Fish *aim(int cast_no) {
  const int order[] = {0,2,4,1,3,2,5,1};
  for (int i=0; i<8; ++i) {
    const Fish *f = &g.fish[order[i]];
    if (!f->away && !(g.seen & (1<<f->kind))) return f;
  }
  int i = order[cast_no%8];
  return &g.fish[g.fish[i].away ? 4 : i];
}

static void bot(PkPad *p) {
  if (g.mode==READY && g.age>=16) {
    const Fish *f = aim(g.casts);
    float lead = f->x + f->dir*16;
    if (f->kind>=2) lead = f->x<90 ? 116 : 78;
    p->swing = pk_clamp((lead-53)/49, .4f, 1.86f);
  } else if (g.mode==SINK) {
    const Fish *f = aim(g.casts-1);
    float dx = f->x-g.x;
    if (g.y < f->base-9) {
      // Keep moving through the shallows, then slow down alongside the target.
      p->tilt_x = g.cast_x<100 ? .36f : -.36f;
    } else {
      if (pk_absf(dx) > f->half+6) p->tilt_x = pk_clamp(dx*.022f,-.56f,.56f);
      if (g.y >= f->base-1 && g.age<240) p->keys=PK_A;
    }
  } else if (g.mode==BITE && g.age>=12+g.casts%6) p->keys=PK_A;
  else if (g.mode==REELING) {
    if (g.tension < (g.held ? 84 : 24)) p->keys=PK_A;
    if (g.fight) p->tilt_x=-g.dir*.53f;
  }
}

const PkGame pk_gone_fishing = {
  "gone-fishing", "GONE FISHING", "Swing to cast, hold {A} when a fish bites.", PK_REMOTE,
  .start=start, .step=step, .draw=draw, .bot=bot
};
