// STACK UP. A sling full of neighbours, all the way to the moon.
#include "../pocket.h"

enum { H = 20, BASE = 76, HISTORY = 3072 };
enum { SWING, DROP, LAND, MISS, TOUR };
enum { HOME, WASH, CAT, GYM, CLUB, GARDEN, SHOP, ROOMS };
typedef struct {
  int x;                     // left edge in the street's coordinates
  uint8_t w, trim, span;      // remaining width, cut off the left, original width
} Floor;

typedef struct {
  Floor floor[HISTORY];
  int n, phase, t, stop, buffer, slow, aligned;
  float camera, scroll, sway;
  int side, facing, half, reach, offset, limit;
  float y, vy;
  int streak, bonus, points, gain, edge;
  float aim;
  int pass;
} Game;
static Game g;

static int roof(void) { return pk.h - 48; }
static int abs_i(int x) { return x < 0 ? -x : x; }
static int calm(void) { return (g.n + 1) % 10 == 0; }
static int snap(void) { return 3 + (g.slow > 0 || calm()); }

// Keep the last 3,072 individual cuts for the ride down. Even a longer
// round can keep climbing, using plain full bays below the retained history.
static Floor story(int i) {
  if (!i || g.n - i >= HISTORY) return (Floor){ -BASE / 2, BASE, 0, BASE };
  return g.floor[i % HISTORY];
}

static int wide(void) { return story(g.n).w; }
static int center(void) { return story(g.n).x + wide() / 2; }

static int reach(void) {
  int across = calm() ? 30 : pk_minf(57, 31 + 0.65f * g.n);
  return pk_minf(across, (pk.w - wide()) / 2 - 4);
}

static void hook(void) {
  g.phase = SWING;
  g.t = 0;
  g.side = -g.side;
  g.facing = -g.side;
  g.half = calm() ? 156 : pk_maxf(70, 144 - 1.55f * g.n);
  g.reach = reach();
  if (g.slow) g.half += 24;
  g.limit = g.half * (g.half > 115 ? 3 : 4);
  g.offset = g.side * g.reach;
  g.y = PK_HUD + 36;
}

static void start(void) {
  g = (Game){0};
  g.side = pk_chance(0.5f) ? 1 : -1;
  hook();
}

static void land(void) {
  Floor old = story(g.n);
  int contact = roof() - pk_round(g.scroll);
  int cut = abs_i(g.offset), w = old.w - cut;
  g.stop = 3;
  g.t = 0;
  if (w <= 0) {
    g.phase = MISS;
    pk_burst(old.x + (g.offset > 0 ? old.w : 0), contact, 10, 1.2f, LCD0, ORANGE);
    pk_sound(S_HURT);
    pk_buzz(PK_HEAVY);
    return;
  }
  g.phase = LAND;
  g.streak = cut ? 0 : g.streak + 1;
  g.bonus = g.streak && g.streak % 3 == 0;
  g.gain = g.bonus ? pk_minf(8, BASE + 6 - w) : 0;
  int x = old.x + (g.offset > 0 ? cut : 0) - g.gain / 2;
  g.n++;
  g.floor[g.n % HISTORY] = (Floor){ x, w + g.gain, g.offset < 0 ? cut : 0, old.w + g.gain };
  g.edge = g.offset > 0 ? old.x + old.w : old.x;
  g.points = g.bonus ? 60 : !cut ? 30 : cut <= 6 || w <= old.w / 4 ? 20 : 10;
  pk_add(g.points);
  pk_puff(x, contact, 5, CREAM);
  pk_puff(x + w, contact, 5, CREAM);
  if (!cut) {
    pk_burst(center(), contact - 4, g.bonus ? 24 : 12, 1.7f, GOLD, CREAM);
    pk_sound(g.bonus ? S_POWER : g.streak % 3 == 1 ? S_SELECT : S_GEM);
    pk_buzz(g.bonus ? PK_HEAVY : PK_MEDIUM);
  } else {
    if (3 * cut >= old.w) g.slow = 120;
    pk_burst(g.edge, contact - H / 2, 5 + cut / 3, 1.5f, LCD5, LCD0);
    pk_sound(cut > 8 ? S_HIT : S_BOUNCE);
    pk_buzz(cut > 8 ? PK_MEDIUM : PK_LIGHT);
  }
}

static float ease(float t) { return t * t * (3 - 2 * t); }
static int tour_time(void) { return 38 + pk_minf(250, g.n * 4); }

static void step(const PkPad *p) {
  // Carry an early press through up to six steps of the incoming lift.
  if ((p->pressed & (PK_A | PK_B)) || p->tap) g.buffer = 6;
  else if (g.buffer && g.phase != SWING) g.buffer--;
  if (g.stop) { g.stop--; return; }
  pk_bits_step();
  if (g.slow && !(g.phase == SWING && g.buffer)) g.slow--;
  g.t++;
  switch (g.phase) {
    case SWING:
      // Lock the column the thumb actually saw, before advancing the pendulum.
      if (g.buffer || g.t > g.limit) {
        g.phase = DROP;
        g.t = g.buffer = 0;
        g.aligned = abs_i(g.offset) <= snap();
        g.vy = 1;
        pk_sound(S_MOVE);
        pk_buzz(PK_LIGHT);
      } else {
        float arc = pk_cos(3.14159265f * g.t / g.half);
        g.offset = pk_round(g.side * g.reach * arc);
        g.facing = g.t / g.half % 2 ? g.side : -g.side;
        g.y = PK_HUD + 41 - 5 * arc * arc;
        g.sway = pk_clamp(center() * 0.085f, -1.8f, 1.8f) * pk_sin(pk.frame * 0.05f);
        if (g.limit - g.t <= 120 && (g.limit - g.t) % 30 == 0) pk_sound(S_TICK);
        break;
      }
      // fall through
    case DROP:
      if (g.aligned) g.offset = pk_toward(g.offset, 0, 1);
      g.y += g.vy;
      g.vy += 0.47f;
      if (g.y >= roof() - H) { g.y = roof() - H; land(); }
      break;
    case LAND: {
      float a = ease(pk_minf(1, g.t / 23.0f));
      Floor old = story(g.n - 1);
      g.camera = pk_mix(old.x + old.w / 2, center(), a);
      g.scroll = (g.n - 1 + a) * H;
      if (g.t == 10 && g.bonus) pk_sound(S_COIN);
      if (g.t >= 24) hook();
      break;
    }
    case MISS:
      g.y += g.vy;
      g.vy += 0.47f;
      if (g.t == 49) { g.phase = TOUR; g.t = 0; }
      break;
    case TOUR: {
      int end = tour_time(), t = g.t < end ? g.t : end;
      float a = 1 - ease((float)t / end);
      int level = pk_round(g.scroll / H);
      g.scroll = g.n * H * a;
      int i = pk_round(g.scroll / H);
      if (i != level && (i % (1 + g.n / 40) == 0)) pk_sound(S_TICK);
      Floor at = story(i);
      g.camera += (at.x + at.w / 2 - g.camera) * 0.18f;
      g.sway *= 0.9f;
      if (g.t >= end + 12) pk_over();
      break;
    }
  }
}

// Aim for the crossing by eye. Sometimes let it swing back for a second look.
static void bot(PkPad *p) {
  if (g.phase != SWING) return;
  if (g.t == 0) {
    g.pass = pk_chance(0.18f);
    int timing = pk_range(-5, 5);
    timing += pk_range(-4, 4);
    g.aim = timing * (3.14f * g.reach / g.half);
  }
  if (g.t >= g.pass * g.half && g.offset * g.side * (g.pass ? -1 : 1) <= g.aim) p->keys = PK_A;
}

static int night(int y);

static void outline(PkArt art, int x, int y, int flags) {
  for (int d = -1; d <= 1; d += 2) {
    pk_art(art, x + d, y, PK_FLASH(LCD1) | flags);
    pk_art(art, x, y + d, PK_FLASH(LCD1) | flags);
  }
}

// The foreman's ears trail his hard hat. His paws follow the two control sticks.
static const char *const HAT[] = {
  "........55555........",
  "......55wyyo555......",
  ".....5wwywyyoyy5.....",
  "....5wwyywyyoyyo5....",
  "....5wyyyyyyoyyo5....",
  "...55yyyyyyyyyyoo55..",
  "..5wwwwyyyyyyyyyyyo5.",
  "..555ooooooooooo5555.",
  ".5kks55555555555skk5.",
  ".5kk5wwwwwwssss5kkk5.",
  "5kkk5ww55www55ws5kkk5",
  "5kkk5ww55www55ws5kkk5",
  "5kkk5sswww55wwws5kkk5",
  ".5kk5swww5555wws5kk5.",
  "..55.5swww55www5.55..",
  "......5sw5ww5s5......",
  ".......5555555......."
};
static const char *const JACKET[] = {
  "..55555555555..",
  ".5drrrrrrrrrd5.",
  ".55ddddddddd55.",
  ".5w5abbbbbab5w5",
  "5ww5bybbbbyb5s5",
  "5ss5bbnnnbbb555",
  ".555555555555.."
};
static const char *const SCARF[][5] = {
  {"..5555....","55rrrr555.","5ddrrrrrr5",".55ddddd5.","...55555.."},
  {"......555.","...555rrr5","555rrrrrd5","5rrrddd55.","55555....."},
  {".......55.",".....55rr5","....5rrrd5","5555rrd5..","5rrdd55..."}
};
static const char *const PAW[] = {
  ".555.", "5www5", "5wws5", ".5s5.", "..5.."
};
static const char *const CAB[] = {
  ".55555555555555555555555555555.",
  "5wwwwwwyyyyyyyyyyyyyyyyyyyyyyo5",
  "5y5oyyyyyyyyyyyyyyyyyyyyyyo5yo5",
  "5ooo555yy555yy555yy555yy555ooo5",
  ".5o555yy555yy555yy555yy555ooo5.",
  "..555555555555555555555555555..",
  "...........5k4www4k5...........",
  "............5544455............",
  "..............555.............."
};

static void driver(int x, int y, int dir) {
  int shrug = g.phase == MISS || g.phase == TOUR;
  int win = g.phase == LAND && g.streak && g.t < 17;
  int bounce = g.phase == LAND && g.t < 5;
  int frame = (pk.frame / 6) % 4;
  if (frame == 3) frame = 1;
  int tilt = shrug ? 0 : dir;
  int h = y + 2 * bounce - win + (pk.frame / 33 % 2);
  int f = dir < 0 ? PK_FLIP_X : 0;
  if (y < -23) return;
  pk_box(x - 14, y, 28, 4, LCD5);
  for (int i = -12; i <= 12; i += 24) {
    pk_disc(x + i, y, 3, LCD5);
    pk_disc(x + i, y, 2, LCD3);
    pk_dot(x + i, y, LCD0);
  }
  if (night(y + 10)) {
    outline(PK_ART(CAB), x - 15, y + 19, 0);
    outline(PK_ART(HAT), x - 10 + tilt, h, 0);
    if (!shrug) outline((PkArt){SCARF[frame], 5}, x + (f ? 8 : -18), y + 12, f);
    pk_box(x - 12, y + 13, 25, 7, LCD1);
  }
  if (!shrug) pk_art((PkArt){SCARF[frame], 5}, x + (f ? 8 : -18), y + 12, f);
  pk_art(PK_ART(JACKET), x - 7, y + 15, 0);
  pk_art(PK_ART(HAT), x - 10 + tilt, h, 0);
  int face = x + tilt;
  if (shrug) {
    pk_box(face - 2, h + 15, 5, 1, SKIN);
    pk_box(face - 1, h + 14, 3, 1, LCD5);
  } else if (frame == 1) pk_box(face - 1, h + 15, 2, 1, SKIN);
  if (shrug || win || (pk.frame + 12) % 137 < 7) {
    for (int i = -3; i <= 3; i += 6) {
      pk_box(face + i - 1, h + 10, 3, 2, CREAM);
      pk_box(face + i - 1, h + 11, 3, 1, LCD5);
      if (win) { pk_dot(face + i, h + 10, LCD5); pk_dot(face + i, h + 11, CREAM); }
      if (shrug) pk_dot(face + i + (i < 0 ? 1 : -1), h + 9, LCD5);
    }
  }
  for (int d = -1; d <= 1; d += 2) {
    int up = (shrug && (g.t >= 5 || g.phase == TOUR)) || (win && dir == d && g.t > 3);
    int a = x + d * 10 + (shrug ? 0 : tilt);
    pk_line(x + d * 9, y + 20, a, y + 15, LCD5);
    pk_disc(a, y + 15, 1, LCD5);
    pk_dot(a, y + 14, CREAM);
    if (up) {
      static const char *const PALM[] = { ".5...5.", "5w555w5", "5wwwww5", ".5sss5.", "..555.." };
      int wave = (g.t / 6) % 2;
      int hand = x + d * (shrug ? 15 : 13), lift = y + 10 - wave;
      PkArt paw = shrug ? PK_ART(PALM) : PK_ART(PAW);
      int left = hand - pk_art_w(paw) / 2;
      pk_line(x + d * 6, y + 18, hand, lift + 4, LCD5);
      pk_line(x + d * 7, y + 18, hand, lift + 5, CREAM);
      if (night(lift)) outline(paw, left, lift, 0);
      pk_art(paw, left, lift, 0);
    } else {
      pk_art(PK_ART(PAW), a - 2, y + 15 + (frame == 2 && d == dir), 0);
    }
  }
  pk_art(PK_ART(CAB), x - 15, y + 19, 0);
}

// The bays are painted in the coordinates of the unbroken wall. A cut only
// changes which columns go with the tower and which go with the falling piece.
typedef struct { int x, y, left, right; } Wall;

static void band(Wall b, int x, int y, int w, int h, int c) {
  int l = x < b.left ? b.left : x;
  int r = x + w > b.right ? b.right : x + w;
  if (r > l) pk_box(b.x + l, b.y + y, r - l, h, c);
}

static void paint(Wall b, int x, int y, PkArt art) {
  static const uint8_t ink[128] = {
    ['0']=LCD0, ['1']=LCD1, ['2']=LCD2, ['3']=LCD3, ['4']=LCD4, ['5']=LCD5,
    ['w']=CREAM, ['y']=GOLD, ['o']=ORANGE, ['k']=BROWN, ['s']=SKIN,
    ['g']=LEAF, ['a']=AQUA, ['b']=BLUE, ['n']=NAVY, ['p']=PLUM
  };
  int from = b.left - x, to = b.right - x;
  if (from < 0) from = 0;
  if (to > pk_art_w(art)) to = pk_art_w(art);
  if (from >= to) return;
  for (int j = 0; j < art.h; j++) {
    const char *row = art.rows[j];
    for (int i = 0; i < to && row[i]; i++)
      if (i >= from && row[i] != '.') pk_dot(b.x + x + i, b.y + y + j, ink[(int)row[i]]);
  }
}

static const char *const WINDOW[] = {
  ".222222222222..",
  ".5555555555552.",
  ".5awaaa5aaab52.",
  ".5abaab5aabb52.",
  ".5wbaab5abbb52.",
  ".5aaabb5bbbn52.",
  ".5aabbb5bbnn52.",
  ".5abbbb5bnnn52.",
  ".5bbbbn5nnnn52.",
  ".5bbnnn5nnnn52.",
  ".5555555555552.",
  "4wwwwwwwwwwww4.",
  "43333333333334.",
  "..............."
};
static const char *const PLANT[] = {
  "..44.44.", ".4gg4gg4", ".43ggg4.", "4gg4g44.", ".44444..", ".5woo5..", "..5kk5..", "..5555.."
};
static const char *const HOME_BAY[] = {
  ".2222222222222222222222.",
  ".5555555555555555555555.",
  ".5bb5baaaaayaaaaaab5bb5.",
  ".5ab5aaaaaywyaaaaaa5ab5.",
  ".5ab5aaaaaa0aaaaaaa5ab5.",
  ".5b5aa000000000000aa5b5.",
  ".5b5a00000000000000a5b5.",
  ".55aa00000000000000aa55.",
  ".5b5a00000000000000a5b5.",
  ".5ab5a000000000000a5ab5.",
  ".5bb5a000000000000a5bb5.",
  "555555555555555555555555",
  "5wwwwwwwwwwwwwwwwwwwww05",
  ".3333333333333333333333."
};
static const char *const TENANT[] = {
  "..55555..", ".5ookkk5.", "5ookkkkk5", "5kkssksk5", "5k5ss5sk5",
  ".5ssss55.", "..5555...", ".5ywwy5..", "5syyyy5.."
};
static const char *const WASH_BAY[] = {
  "5......................5",
  "5..5.....5.5....5...5..5",
  "555555555555555555555555",
  "5.yy....bbabb..ww...ww.5",
  "5yyyy..bbaaaab.ww...ww.5",
  "5.yyo..abaaaab.ww...ww.5",
  "5.yyo...baaaa..waa..waa5",
  "5.yyo...baaaa..aaa..aaa5",
  "5.......bbbbb..........5",
  "555555555555555555555555",
  "5wwwwwwwwwwwwwwwwwwwww05",
  "5..5..5..5..5..5..5..5.5",
  "5..5..5..5..5..5..5..5.5",
  "555555555555555555555555"
};
static const char *const KITTY[] = {
  ".55.......55.",
  ".5o55...55o5.",
  ".5os55555so5.",
  ".5oooookkyy5.",
  "5yoyowooyyyk5",
  "5yo5www5yyyk5",
  "5ww5www5wwww5",
  "5wwww5wwwwww5",
  ".5ww5w5wwws5.",
  "..55wwww555..",
  ".5yy5ww5yoy5.",
  ".5ww5ss5wws5.",
  ".55555555555."
};
static const char *const GYM_BAY[] = {
  ".........55555..........",
  "........5kkook5.........",
  "........55kk555.........",
  "....55..5s5s5s5..55.....",
  "..5555...5sss5...5555...",
  "..5455....555....5545...",
  "55444555555555555444555.",
  "2244452ss22222ss2444522.",
  "..5455.5s5bbb5s5.5545...",
  "..5555..5bbybb5..5555...",
  "....55...5bbb5...55.....",
  "........5nn5nn5.........",
  ".......5ww5.5ww5........",
  ".......5555.5555........"
};
static const char *const LIFT[] = {
  "....55...........55.....",
  "..5555...........5555...",
  "55444555555555555444555.",
  "224445ss2222222ss444522.",
  "..54555s55555555s5545...",
  "..55555s5kkook55s5555...",
  "....555s5s5s5s55s55.....",
  "......555sssss555.......",
  "........55sss55.........",
  "........5bbybb5.........",
  ".........5bbb5..........",
  "........5nn5nn5.........",
  ".......5ww5.5ww5........",
  ".......5555.5555........"
};
static const char *const BALL[] = {
  ".....4.....", "...54445...", "..5awaab5..", ".5wabwabb5.", ".5abwawbn5.",
  ".5wabwabn5.", "..5abbnb5..", "...55555..."
};
static const char *const FLOWER[] = {
  "...yy....", "..ywwy...", "..ywoy...", "...oo....", ".44.4.44.", "4gg44ggg4",
  ".4gg4gg4.", "..44444..", ".5wooook5", ".5oookkk5", "..5kkkk5.", "..55555.."
};
static const char *const DOOR[] = {
  "555555555555555555555555",
  "5yywwwyyywwwyyywwwyyyww5",
  "5yywwwyyywwwyyywwwyyyww5",
  "5oowwwooowwwooowwwoooww5",
  ".55ss5555ss5555ss5555ss5",
  "..55555555555555555555..",
  "..5abbb5nnnnnnnn5aabb5..",
  "..5aabb5nnnnnnnn5waab5..",
  "..5aaab5nnnnnnnn5aabb5..",
  "..5babb5nnnnnnnn5abbb5..",
  "..5bbbn5nnnnnnnn5bbbb5..",
  "..555555nnnnnnnn555555..",
  "..52222555555555522225..",
  ".555555wwwwwwwwww555555."
};

// Different sides to the same address. The opening next to the centre bay
// stays readable even after a few floors have shed their outermost windows.
static const char *const ROUND_WINDOW[] = {
  "....222222.....",
  "...55555555....",
  "..5awaaaabb5...",
  ".5awaababbnb5..",
  ".5waababbnbb5..",
  ".5aababbnbbn5..",
  ".5ababbbbbnn5..",
  ".555555555555..",
  ".5bbbbn5bbnn5..",
  ".5bbnnn5bnnn5..",
  ".555555555555..",
  "4wwwwwwwwwwww4.",
  "43333333333334."
};
static const char *const BAKERY[] = {
  "555555555555555",
  "yyywwwyyywwwyyy",
  "yyywwwyyywwwyyy",
  "ooowwwooowwwooo",
  "5o5ss55o55ss5o5",
  "555555555555555",
  "5waabbbbbbbbn55",
  "5aabbbbnnnnnn55",
  "5bb555nn555bn55",
  "5n5ywy55ywy5n55",
  "5nyoyooyooyon55",
  "5wwwwwwwwwwww55",
  "522222222222255",
  "555555555555555"
};
static const char *const BOOKS[] = {
  "222222222222222",
  "555555555555522",
  "54ba4yw4b443522",
  "5wbabyw3b302522",
  "5wba0yw0b002522",
  "555555555555522",
  "5kkk444k4kkk522",
  "54wwww5k4kkk522",
  "5455555k4554522",
  "54abba54bwa4522",
  "555555555555522",
  "5w0000500001522",
  "522322522322522",
  "555555555555522"
};
static const char *const SPEAKER[] = {
  "nn5555555555nnn",
  "nn5333333335nnn",
  "nn5344554435nnn",
  "nn5345aa5435nnn",
  "nn5344554435nnn",
  "nn5333443335nnn",
  "nn5355555535nnn",
  "nn5544444455nnn",
  "nn5455aa5545nnn",
  "nn545abba545nnn",
  "nn5455aa5545nnn",
  "nn5544444455nnn",
  "nn5355555535nnn",
  "nn5555555555nnn"
};
static const char *const TOWEL[] = {
  "5w0000052222055",
  "5waaaab5aaabb55",
  "5waaabb5aabbb55",
  "5waabbb5abbbb55",
  "5wabbbb5bbbbn55",
  "5wbbbbb5bbbnn55",
  "5wbbbnn5bbnnn55",
  "5wbbnnn5bnnnn55",
  "5wbnnnn5nnnnn55",
  "555555555555555",
  "5ww5ywwwy5wwwww",
  "5..5yyyyy5.5..5",
  "5..5woowo5.5..5",
  "555555555555555"
};
static const char *const BUSH[] = {
  "......44......4",
  "....44wg44..44g",
  "..44gggggg44ggg",
  ".4ggggg3ggggg33",
  "4ggggg333ggg333",
  "4gggg3333334333",
  "44333333344.444",
  "..4444444......",
  "555555555555555",
  "5wwwwwwwwwwwwww",
  "5kkookkkookkkok",
  ".55555555555555"
};

static void side_bay(Wall b, int x, int kind, int right, int tick) {
  if (x >= b.right || x + 15 <= b.left) return;
  int beat = tick / 13 % 2;
  switch (kind) {
    case SHOP:
      paint(b, x, 3, PK_ART(BAKERY));
      break;
    case WASH:
      paint(b, x, 3, PK_ART(TOWEL));
      break;
    case CAT:
      paint(b, x, 3, right ? PK_ART(BOOKS) : PK_ART(ROUND_WINDOW));
      break;
    case CLUB:
      paint(b, x, 3, PK_ART(SPEAKER));
      if (beat) band(b, x + 6, 12, 2, 1, PLUM);
      break;
    case GARDEN:
      paint(b, x, 5, PK_ART(BUSH));
      paint(b, x + 4 + beat, 5, PK_ART(FLOWER));
      break;
    case HOME:
      paint(b, x, 3, PK_ART(ROUND_WINDOW));
      if (right) paint(b, x + 5, 9, PK_ART(PLANT));
      break;
    case GYM:
      paint(b, x, 3, PK_ART(WINDOW));
      band(b, x + 1, 10, 12, 1, CREAM);
      band(b, x + 1, 11, 12, 1, BLUE);
      break;
  }
}

static void bay(Wall b, int m, int kind, int tick) {
  int x = m - 12, beat = tick / 15 % 2;
  switch (kind) {
    case HOME:
      paint(b, x, 3, PK_ART(HOME_BAY));
      paint(b, x + 7, 5 + beat, PK_ART(TENANT));
      band(b, x + 15, 12, 3, 2, BROWN);
      band(b, x + 17, 10 + beat, 2, 3, BROWN);
      band(b, x + 17 + beat, 9 + beat, 2, 2, SKIN);
      if (tick % 151 < 7) band(b, x + 9, 9 + beat, 4, 1, SKIN);
      break;
    case WASH:
      band(b, x, 3, 24, 14, LCD2);
      paint(b, x, 3, PK_ART(WASH_BAY));
      band(b, x + 8 + beat, 11, 5, 1, BLUE);
      break;
    case CAT:
      band(b, x, 3, 24, 14, LCD4);
      band(b, x + 1, 4, 22, 12, NAVY);
      band(b, x + 17, 13, 5, 3, LCD5);
      band(b, x + 18, 14, 3, 1, ORANGE);
      band(b, x + 19, 9 + beat, 4, 5, LCD5);
      band(b, x + 20, 10 + beat, 2, 4, GOLD);
      band(b, x + 20 - beat, 9 + beat, 2, 1, CREAM);
      paint(b, m - 7, 4, PK_ART(KITTY));
      if (tick % 173 < 10) band(b, m - 4, 9, 5, 1, CREAM);
      break;
    case GYM:
      paint(b, x, 3, tick / 30 % 2 ? PK_ART(LIFT) : PK_ART(GYM_BAY));
      break;
    case CLUB:
      band(b, x, 3, 24, 14, NAVY);
      paint(b, m - 5, 3, PK_ART(BALL));
      for (int j = 0; j < 8; j++) {
        static const int bulbs[] = { GOLD, AQUA, PLUM, BLUE };
        int c = bulbs[(j + tick / 9) % 4];
        band(b, x + 3 * j, 14 + (j + beat) % 2, 2, 2, c);
        if (j < 2 || j > 5) band(b, x + 3 * j, 5 + j * 3 % 7, 2, 2, c);
      }
      break;
    case GARDEN:
      band(b, x, 3, 24, 14, LCD1);
      paint(b, x + beat, 5, PK_ART(FLOWER));
      paint(b, x + 8, 9, PK_ART(PLANT));
      paint(b, x + 15 - beat, 5, PK_ART(FLOWER));
      break;
    case SHOP:
      paint(b, x, 3, PK_ART(DOOR));
      break;
  }
}

// x is the first surviving column. Both halves share the same original midpoint.
static void facade(int x, int y, int w, int trim, int span, int level, int squash) {
  if (w <= 0 || y >= pk.h || y + H < PK_HUD) return;
  Wall b = { x - trim, y + squash / 2, trim, trim + w };
  int kind = (level + ROOMS - 1) % ROOMS;
  int m = span / 2, t = pk.frame + 19 * level;
  static const int stripe[] = { BLUE, GOLD, ORANGE, AQUA, PLUM, LEAF, GOLD };
  int top = y + squash;
  int border = w <= 3 ? 2 : 1;
  if (night(top + 6)) pk_frame(x - border, top - 1, w + 2*border, H - squash + 2, LCD0);
  if (w <= 3) {
    pk_box(x - 1, top, w + 2, H - squash, LCD5);
    pk_box(x, top + 1, w, H - squash - 2, ORANGE);
    for (int j = 3; j < H - 1; j += 4) pk_box(x, y + j, w, 2, GOLD);
    return;
  }
  pk_box(x, top, w, H - squash, LCD5);
  pk_box(x, top + 3, w, 14 - squash, kind == CLUB ? NAVY : kind == CAT ? LCD1 : LCD0);
  for (int i = 12; i < m; i += 15) {
    side_bay(b, m + i, kind, 1, t);
    side_bay(b, m - i - 15, kind, 0, t);
  }
  bay(b, m, kind, t);
  pk_box(x, top, w, 1, LCD5);
  pk_box(x, top + 1, w, 1, CREAM);
  pk_box(x, top + 2, w, 1, stripe[kind]);
  pk_box(x, y + 17, w, 1, CREAM);
  pk_box(x, y + 18, w, 1, LCD3);
  pk_box(x, top, 1, H - squash, LCD5);
  pk_box(x + w - 1, top, 1, H - squash, LCD5);
  if (w >= 22) {
    pk_box(x + 1, top + 2, 1, H - 4 - squash, LCD1);
    pk_box(x + w - 2, top + 2, 1, H - 4 - squash, LCD3);
  }
}

static const char *const CLOUD[] = {
  "..................000000......................",
  "................0000000000....................",
  "...............000000000000...................",
  "..............00000000000000..................",
  "..............000000000000000..00000..........",
  ".......00000.000000000000000000000000.........",
  ".....000000000000000000000000000000000........",
  "....00000000000000000000000000000000000.......",
  "....00000000000000000000000000000000000000....",
  "..000000000000000000000000000000000000000000..",
  ".00000000000000000000000000000000000000000000.",
  "0000000000000000000000000000000000000000000000",
  "...........11111111111111111111111111111......",
  "....22222222222222222222222222222222222222...."
};
static const char *const TREE[] = {
  "...........4444444..........",
  ".........44000001144........",
  "........4000111111224.......",
  ".......401111101111124......",
  ".......401011111112224......",
  "....44401111111112222244....",
  "...4001111111111122122124...",
  "..401101111111222111111224..",
  "..401111112111111111111224..",
  ".40111111221111111122222224.",
  ".40111112222111111222221224.",
  "4011111111111111222122111224",
  "4011111111111112222111111224",
  "4111122221111122221111122224",
  "4111222222221222211111222234",
  "4112222222222222112222222334",
  ".42222221222222222222232334.",
  ".43222222222322222222333334.",
  "..433332223333222233333334..",
  "...4444333343333333433444...",
  ".......444444344444444......",
  ".........43.434..34.........",
  "..........43423434..........",
  "...........442344...........",
  "............4234............",
  "............4234............",
  "............4234............",
  "............4234............",
  "...........432334...........",
  "..........44444444.........."
};
static const char *const TANK[] = {
  ".......33.......",
  ".....333333.....",
  "...3333333333...",
  ".33333333333333.",
  "3333333333333333",
  "..322222222333..",
  "..321222222333..",
  "..321222222333..",
  "..333333333333..",
  "..321222222333..",
  "..322222223333..",
  "..333333333333..",
  "...3.3....3.3...",
  "...3..3..3..3...",
  "...3...33...3...",
  "...3..3..3..3...",
  "...3.3....3.3...",
  "...33......33..."
};
static const char *const WALKER[] = {
  "..55555..",
  ".5w00005.",
  ".50001155",
  ".55555555",
  ".544ss5..",
  ".54ss55..",
  "..5sss5..",
  "..5555...",
  ".522205..",
  ".5w5205..",
  "..55555.."
};
static const char *const FEET[][3] = {
  {"..5445...", ".55.455..", ".55..55.."},
  {"..5445...", "...55....", "...555..."},
  {"..5445...", "..5.54...", ".55.555.."}
};
static const char *const GULL[][4] = {
  {"4.....4",".44.44.","...4...","......."},
  {".......","444.444","...4...","......."},
  {".......","...4...",".44.44.","4.....4"}
};

static void town(int scroll) {
  int y = roof() + scroll / 5;
  if (y > pk.h + 38) return;
  static const int skyline[] = { 6, 15, 10, 26, 16, 11, 5, 14, 19, 11, 23, 10, 16, 32, 27, 8, 13 };
  for (int i = 0; i < 17; i++) {
    int a = i * 10 - 4, b = y - skyline[i];
    pk_box(a, b, 11, pk.h, LCD2);
    pk_box(a + 2, b - 2, 6, 2, LCD2);
    if (i % 3 == 0) pk_box(a + 5, b - 7, 1, 7, LCD2);
    for (int j = 0; j < 3; j++) {
      pk_box(a + 2, b + 4 + j * 5, 2, 2, LCD1);
      pk_box(a + 6, b + 4 + j * 5, 2, 2, LCD1);
    }
  }
  y = roof() + 1 + scroll / 3;
  if (y > pk.h + 24) return;
  pk_art(PK_ART(TANK), 9, y - 22, 0);
  for (int i = 0; i < 6; i++) {
    int a = i * 29 - 7, b = y - (i * 9 + 4) % 13;
    pk_box(a, b, 30, pk.h, LCD3);
    pk_box(a + 21, b - 4, 5, 4, LCD3);
    pk_box(a, b + 1, 29, 1, LCD2);
    for (int j = 0; j < 4; j++) {
      pk_box(a + 4 + 6 * j, b + 5, 3, 5, LCD2);
      pk_box(a + 4 + 6 * j, b + 13, 3, 5, LCD2);
    }
  }
  for (int i = 0; i < 4; i++) {
    int a = 4 + i * 41, b = y + 8 + i % 2 * 4;
    pk_box(a, b, 32, pk.h, LCD2);
    for (int j = 0; j < 7; j++) pk_box(a + 2*j - 1, b - j, 34 - 4*j, 2, LCD4);
    pk_box(a + 5, b - 10, 3, 7, LCD4);
    pk_box(a + 4, b - 10, 5, 1, LCD3);
    pk_box(a + 2, b + 2, 28, 1, LCD3);
    for (int window = 5; window <= 23; window += 9) {
      pk_box(a + window, b + 5, 6, 8, LCD3);
      pk_box(a + window + 1, b + 6, 4, 5, LCD1);
      pk_box(a + window + 1, b + 7, 4, 1, LCD3);
    }
  }
}

static void street(int scroll, int center_x) {
  int y = roof() + 26 + scroll;
  if (y >= pk.h + 32) return;
  pk_box(0, y - 3, pk.w, 10, LCD1);
  pk_box(0, y - 3, pk.w, 1, LCD4);
  for (int i = 0; i < 2; i++) {
    int x = i ? pk.w - 20 : 19;
    pk_box(x - 11, y - 1, 22, 2, LCD2);
    pk_art(PK_ART(TREE), x - 14, y - 30, i);
  }
  pk_box(0, y + 7, pk.w, 2, LCD0);
  pk_box(0, y + 9, pk.w, pk.h, LCD3);
  pk_box(0, y + 9, pk.w, 3, LCD4);
  pk_box(0, y + 12, pk.w, 1, LCD5);
  for (int x = 2; x < pk.w; x += 16) {
    pk_box(x, y + 3, 1, 9, LCD2);
    pk_box(x + 1, y + 9, 14, 2, LCD2);
    pk_box(x + 2, y + 17, 9, 2, LCD1);
  }
  pk_box(center_x - BASE / 2, y - 6, BASE, 6, LCD5);
  for (int x = center_x - BASE / 2 + 1; x < center_x + BASE / 2 - 6; x += 8) {
    pk_box(x, y - 5, 7, 2, LCD4);
    pk_box(x + 3, y - 2, 5, 1, LCD4);
  }
  for (int i = 0; i < 3; i++) {
    pk_box(center_x - 10 - 2*i, y - 6 + 2*i, 20 + 4*i, 1, LCD0);
    pk_box(center_x - 10 - 2*i, y - 5 + 2*i, 20 + 4*i, 1, LCD3);
  }
}

static void people(int scroll, int cx) {
  if (scroll > 36) return;
  for (int i = 0; i < 2; i++) {
    int clock = (pk.frame / 3 + 23 + i * 23) % 111;
    if (clock > 86) continue;
    int x = cx + (86 - clock) * (i ? 1 : -1);
    int frame = (pk.frame / 7 + i) % 3;
    int y = roof() + scroll + 28 - (clock > 76 ? (clock - 76) : 0);
    pk_box(x - 5, y, 10, 1, LCD3);
    pk_art(PK_ART(WALKER), x - 4, y - 14 + (frame == 1), i);
    pk_art((PkArt){FEET[frame], 3}, x - 4, y - 3, i);
  }
}

static const char *const BALLOON[] = {
  "......3333333......",
  "....33000010033....",
  "...3010000001103...",
  "..301100000011103..",
  ".30111000000111203.",
  ".30111000000111223.",
  "3011100000000111223",
  "3011100000000111223",
  "3000000000000011123",
  "3yyyyyyyyyyyyyyooo3",
  "3yoyyoyyoyyoyyoyoo3",
  "3oo0oo0oo0oo0oo0oo3",
  ".30111000000111223.",
  ".30111000000111223.",
  "..301110000111223..",
  "..301110000111223..",
  "...3011100111223...",
  "....30110011223....",
  ".....320001123.....",
  "......3333333......",
  "......3.....3......",
  ".......3.4.3.......",
  ".......30043.......",
  "......3444443......",
  ".......32123.......",
  ".......32233.......",
  "........333........"
};
static const char *const PLANE[] = {
  "................3333......",
  "...333..........3003......",
  "...303..333333333333......",
  "...3013......32..3........",
  "....3013333..32..333333...",
  "...330000002303303003003..",
  "..3333100000000000003333..",
  ".....3332111111111113323..",
  "........333333333333333...",
  ".........3333333333.......",
  "................3.........",
  "...............343........"
};
static const char *const SATELLITE[] = {
  "................2..........",
  "...............2...........",
  "..............1..1.........",
  ".............0111..........",
  ".............100...........",
  "..........1111111..........",
  "111111111.1000121.111111111",
  "143343341.1211021.143343341",
  "144344341111222211143443441",
  "133333331.1000031.133333331",
  "143343341.1211131.143343341",
  "111111111.1111111.111111111",
  "............232............",
  "...........21112..........."
};
static const char *const LUNA[] = {
  "..........111111111..........",
  "........1100000000011........",
  "......11000000000000011......",
  ".....1000000000000000001.....",
  "....100000000000000000001....",
  "...10000011100000000000001...",
  "...10000122210000000000001...",
  "..1000012222100000000000001..",
  ".100000111110000000000000011.",
  ".100000011100000011100000011.",
  "10000000000000000121000000112",
  "10000000000000000010000000112",
  "10000000000000000000000001112",
  "10000000000000000000000001112",
  "10000000000000000000000011112",
  "10000000001100000000000111112",
  "10000000001200000000001111112",
  "10000000000000000000011111122",
  "11000000000000000000111221122",
  ".100000000000000001111222212.",
  ".110000000000000011111222222.",
  "..1100000111100111111111122..",
  "...11000122211111111111122...",
  "...21100111111111111111222...",
  "....211111111111111111222....",
  ".....2211111111111111222.....",
  "......22211111111112222......",
  "........2222222222222........",
  "..........222222222.........."
};
static const char *const PENNANT[][6] = {
  {"yyyoo....","yywyyoooo","ywwwyyyyy","yywyyyyyo","yyyyyoooo",".....oooo"},
  {"...yyyyyy","yyyyyyyyy","yywyyyyoo","ywwwyoooo","yywyo....","yyy......"}
};

// Scroll is distance climbed in pixels. The rim is highest at mid-screen.
static int rim(int scroll) { return (scroll - 370) * 3 / 4; }
static int night(int y) { return y + 2 < rim(pk_round(g.scroll)); }

static void airmail(int scroll) {
  int v = (scroll - 123) / 2;
  if (v < pk.h && v > -30) {
    int x = 15 + pk_round(7 * pk_sin(pk.frame * 0.011f));
    int y = v + pk_round(2 * pk_sin(pk.frame * 0.033f));
    pk_art(PK_ART(BALLOON), x, y, 0);
    if (pk.frame / 7 % 10 == 0) pk_dot(x + 9, y + 20, GOLD);
  }
  for (int j = 0; j < 2; j++) {
    int h = (scroll - 200) / 2 - 62 * j;
    if (h < PK_HUD - 12 || h >= pk.h) continue;
    int a = (pk.frame / 3 + 127 * j) % (pk.w + 75) - 37;
    int x = j ? pk.w - a - 26 : a;
    int y = h + pk_round(3 * pk_sin(pk.frame * 0.034f));
    int prop = pk.frame / 3 % 2 ? 3 : 1;
    pk_box(x + (j ? 27 : -27), y + 6, 26, 1, LCD0);
    pk_box(x + (j ? 39 : -33), y + 8, 20, 1, LCD0);
    pk_art(PK_ART(PLANE), x, y, j);
    pk_box(x + (j ? 0 : 25), y + 6 - prop, 1, 2 * prop + 1, LCD3);
  }
}

static void orbit(int scroll) {
  int edge = rim(scroll);
  if (edge < PK_HUD - 25) return;
  // A curved, four-colour cut through the atmosphere, viewed side on.
  if (edge >= pk.h + 18) pk_clear(LCD5);
  else for (int x = 0; x < pk.w; x += 2) {
    int d = x - pk.w / 2;
    int y = edge + d * d / 290;
    pk_box(x, PK_HUD, 2, y - 17 - PK_HUD, LCD5);
    pk_box(x, y - 17, 2, 10, LCD4);
    pk_box(x, y - 7, 2, 4, LCD3);
    pk_box(x, y - 3, 2, 2, LCD2);
    pk_box(x, y - 1, 2, 5, LCD0);
  }
  static const uint8_t STARS[][2] = {
    {6,32},{28,21},{48,28},{115,4},{43,7},{128,19},{152,24},{136,7},
    {21,54},{7,69},{22,97},{6,117},{37,105},{42,75},{34,131},{51,121},
    {61,45},{68,61},{63,82},{88,38},{84,16},{99,68},{92,106},{82,135},
    {121,41},{146,46},{137,68},{123,90},{143,104},{153,89},{112,118},
    {145,133},{130,110},{58,103},{96,84},{125,136},{18,126},{109,33}
  };
  for (int i = 0; i < (int)(sizeof STARS / sizeof *STARS); i++) {
    int x = STARS[i][0], y = (STARS[i][1] + scroll / 9) % (pk.h + 4) - 2;
    if (y > edge - 14) continue;
    int blink = (pk.frame / 11 + i * 5) % 17;
    int c = i % 3 ? LCD2 : LCD0;
    if (blink == 0 || (i % 7 == 0 && blink < 8)) {
      pk_box(x - 1, y, 3, 1, LCD2);
      pk_box(x, y - 1, 1, 3, LCD2);
      c = LCD0;
    }
    pk_dot(x, y, c);
  }
  int sat = (scroll - 390) % 440;
  if (sat >= 0 && sat < 356) {
    int x = 18 + pk_round(10 * pk_sin(pk.frame * 0.019f));
    int y = sat / 2 + pk_round(3 * pk_sin(pk.frame * 0.043f));
    pk_art(PK_ART(SATELLITE), x, y, 0);
    if (pk.frame / 12 % 3) pk_dot(x + 16, y, GOLD);
  }
  if (scroll > 524) {
    int x = pk.w - 43, y = pk_minf(86, (scroll - 554) / 3);
    pk_art(PK_ART(LUNA), x, y, 0);
    pk_box(x + 13, y - 10, 1, 14, LCD3);
    pk_dot(x + 13, y - 11, LCD0);
    pk_art((PkArt){PENNANT[pk.frame / 16 % 2], 6}, x + 14, y - 10, 0);
    pk_box(x + 14, y + 4, 4, 1, LCD2);
  }
  if (pk.frame >= 80 * PK_FPS) {
    int t = (pk.frame - 80 * PK_FPS) % 352;
    int x = pk.w - 2*t, y = 16 + t;
    if (x > -40) {
      pk_line(x + 30, y - 15, x + 9, y - 5, LCD3);
      pk_line(x + 8, y - 4, x, y, LCD1);
      pk_box(x - 1, y - 1, 3, 3, LCD0);
      pk_dot(x, y, CREAM);
    }
  }
}

static void sky(int scroll) {
  if (rim(scroll) > pk.h + 18) {
    orbit(scroll);
    return;
  }
  pk_clear(LCD1);
  int sundown = 44 + scroll / 6;
  if (sundown < pk.h + 16) {
    pk_disc(129, sundown, 14, LCD0);
    pk_box(113, sundown + 6, 19, 1, LCD1);
    pk_box(120, sundown + 9, 24, 1, LCD1);
  }
  for (int i = 0; i < 4; i++) {
    int u = (i * 75 + pk.frame / 9 + 45) % (pk.w + 64) - 48;
    int v = (i * 41 + scroll / 4 + 32) % 155 - 1;
    pk_art(PK_ART(CLOUD), u, v, i % 2);
    pk_box(u - 6, v + 16, 12, 1, LCD0);
  }
  for (int i = 0; i < 3; i++) {
    int u = pk.w - (pk.frame / 3 + 24 + i * 13) % (pk.w + 33);
    int v = 31 + scroll / 3 + 6 * i;
    int wing = (pk.frame / 9 + i) % 4;
    pk_art((PkArt){GULL[wing == 3 ? 1 : wing], 4}, u, v, 0);
  }
  town(scroll);
  airmail(scroll);
  orbit(scroll);
}

static int sway(int i) {
  float bend = pk_clamp(1 - (g.scroll / H - i) / 5, 0, 1);
  return pk_round(g.sway * bend * pk_minf(1, i / 4.0f));
}

static void building(int ox, int scroll) {
  int first = (roof() + scroll - pk.h) / H;
  if (first < 0) first = 0;
  for (int i = first; i <= g.n; i++) {
    Floor f = story(i);
    int y = roof() + scroll - H * i;
    if (y < PK_HUD - H) break;
    int x = ox + f.x + sway(i);
    int landed = i == g.n && g.phase == LAND;
    if (landed && g.gain) {
      int unbuilt = pk_round(g.gain * (1 - ease(pk_minf(1, g.t / 13.0f))));
      x += unbuilt / 2;
      f.w -= unbuilt;
      f.trim += unbuilt / 2;
    }
    facade(x, y, f.w, f.trim, f.span, i, landed && g.t < 4 ? 2 : 0);
  }
  if (g.phase == LAND && g.offset) {
    int age = g.t, dir = g.offset > 0 ? 1 : -1;
    int x = ox + sway(g.n) + g.edge + (dir < 0 ? g.offset : 0);
    int y = roof() + scroll - H * g.n;
    facade(x + dir * age / 2, y + age * age / 5, abs_i(g.offset),
           dir < 0 ? 0 : wide(), story(g.n-1).w, g.n, 0);
  }
}

static void arrow(int x, int y, int color) {
  if (night(y)) for (int j = 0; j < 6; j++) pk_box(x - 5 + j, y + j - 1, 11 - 2*j, 1, LCD0);
  for (int j = 0; j < 4; j++) pk_box(x - 3 + j, y + j, 7 - 2*j, 1, LCD5);
  pk_box(x - 1, y + 1, 3, 1, color);
  pk_dot(x, y + 2, color);
}

static void sling(int car, int y, int m, int load, int w) {
  int dark = night(load - 5);
  int spread = w < 16 ? 0 : w / 2 - 5;
  for (int i = -1; i <= 1; i += 2) {
    int end = m + i * spread;
    pk_line(car + i, y + 26, end, load - 2, dark ? LCD0 : LCD5);
    if (dark) pk_box(end - 3, load - 3, 7, 4, LCD0);
    pk_box(end - 2, load - 2, 5, 2, LCD5);
    pk_box(end - 1, load - 1, 3, 1, GOLD);
  }
}

// The roof shadow measures overlap, the lamps mark the actual support.
static void guide(int cx, int m, int load, int w, int car, int y) {
  int timed = g.limit - g.t < 120;
  int near = abs_i(g.offset) <= snap();
  int cover = w - abs_i(g.offset);
  int miss = !near && cover <= 0;
  int left = cx - w / 2;
  if (cover > 0) pk_box(left + (g.offset > 0 ? g.offset : 0), roof() + 1, cover, 1, near ? GOLD : LCD3);
  for (int i = -1; i <= 1; i += 2) {
    int end = left + (i == 1 ? w : -4);
    if (night(roof())) pk_box(end - 1, roof() - 2, 6, 5, LCD0);
    pk_box(end, roof() - 1, 4, 3, LCD5);
    pk_box(end + 1, roof(), 2, 1, near || calm() ? GOLD : CREAM);
    if (near) pk_box(end + 1, roof() - 3, 2, 1, GOLD);
  }
  int bob = pk_round(1.5f * pk_sin(pk.frame * 0.11f));
  arrow(m, load + H + 4 + bob, miss || timed ? RED : near ? GOLD : CREAM);
  if (miss) {
    pk_box(m - 2, load + H + 9, 5, 9, LCD5);
    pk_sign(m - 2, load + H + 10, '!', RED);
  }
  if (timed) {
    int x = car + 23 * g.side;
    pk_disc(x, y + 10, 7, LCD0);
    pk_disc(x, y + 10, 6, LCD5);
    pk_num(x - 2, y + 7, (g.limit - g.t) / 60 + 1, RED);
  }
}

static void crane(int cx) {
  int pull = g.phase == TOUR ? -g.t * 2 : 0;
  if (pull <= -48) return;
  int y = PK_HUD + 3 + pull;
  int m = cx + g.offset;
  int car = cx + pk_round(g.offset * 0.74f);
  int dir = g.facing;
  int w = wide(), load = pk_round(g.y);
  pk_box(0, y - 3, pk.w, 5, LCD4);
  for (int i = 0; i < pk.w; i += 8) {
    pk_box(i, y - 2, 6, 2, LCD2);
    pk_dot(i, y - 2, LCD3);
  }
  pk_box(0, y + 1, pk.w, 1, LCD5);
  if (g.phase == LAND) {
    // Start where the trolley stopped, even if half the house just fell off.
    int old = pk.w / 2 + sway(g.n - 1) + pk_round(g.offset * 0.74f);
    int target = pk.w / 2 + sway(g.n);
    car = pk_round(pk_mix(old, target - g.side * reach() * 0.74f, ease(g.t / 24.0f)));
    if (g.t >= 9) {
      int start = (pk.w + w) / 2 + 2;
      float a = (24 - g.t) / 15.0f;
      m = target - g.side * pk_round(pk_mix(reach(), start, a * a));
      load = PK_HUD + 36;
      if (g.t >= 16) sling(car, y, m, load, w);
      facade(m - w / 2, load, w, 0, w, g.n + 1, 0);
    }
  } else if (g.phase != TOUR) {
    if (g.phase == SWING) {
      sling(car, y, m, load, w);
      guide(cx, m, load, w, car, y);
    }
    facade(m - w / 2, load, w, 0, w, g.n + 1, 0);
  }
  driver(car, y, dir);
}

static void flash(int cx) {
  if (g.phase != LAND) return;
  int t = g.t;
  if (g.gain && t > 3 && t < 23) {
    static const char *const GROW[] = {
      ".55....", ".5y5...", ".5wy5..", "55wwy5.", ".5wy5..", ".5y5...", ".55...."
    };
    int gap = (wide() - g.gain) / 2 + 2 + t / 2;
    int y = roof() + pk_round(g.scroll) - H * g.n + 6;
    pk_art(PK_ART(GROW), cx - gap - 6, y, PK_FLIP_X);
    pk_art(PK_ART(GROW), cx + gap, y, 0);
  }
  if (g.streak && t < 18) {
    int r = 4 + t * 2;
    pk_ring(cx, roof() - 6, r, GOLD);
    pk_ring(cx, roof() - 6, r + 1, CREAM);
    for (int i = 0; i < 6; i++) {
      int x = cx + pk_round(pk_sin(1.047f * i) * (r + 4));
      int y = roof() - 6 + pk_round(pk_cos(1.047f * i) * (r + 4));
      pk_box(x - 2, y, 5, 1, CREAM);
      pk_box(x, y - 2, 1, 5, CREAM);
    }
  }
  int x = cx - 8 + (t > 9 ? g.side * (t - 9) * 3 / 2 : 0);
  int y = roof() - H - 7 - t / 2;
  for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) {
    int c = LCD5;
    if (!i && !j) continue;
    pk_sign(x + i, y + j, '+', c);
    pk_num(x + i + 6, y + j, g.points, c);
  }
  pk_sign(x, y, '+', g.streak ? GOLD : CREAM);
  pk_num(x + 6, y, g.points, g.streak ? GOLD : CREAM);
}

// The floor total stays on the HUD. Count past the windows from the top down.
static void tally(void) {
  if (g.phase != TOUR) return;
  int n = g.n - pk_round(g.scroll / H);
  if (!n) return;
  int x = 19, y = roof() - H / 2 - 8;
  int tail = g.t - tour_time();
  if (tail > 0) x -= tail * 4;
  pk_box(x - 15, y - 2, 30, 22, LCD0);
  pk_box(x - 16, y - 1, 32, 20, LCD0);
  pk_box(x - 14, y - 1, 28, 20, LCD5);
  pk_box(x - 15, y, 30, 18, LCD5);
  for (int j = -4; j <= 4; j++) {
    pk_box(x + 15, y + 8 + j, 5 - abs_i(j), 1, LCD0);
    pk_box(x + 15, y + 8 + j, 4 - abs_i(j), 1, LCD5);
  }
  pk_num_big(x, y + (n < 100 ? 2 : 5), n, GOLD, n < 100 ? 2 : 1);
}

static void hud(void) {
  static const char *const ICON[] = {
    "..555..",".5www5.",".55w55.",".5www5.",".55w55.",".5www5.",".55w55.","5555555"
  };
  static const char *const GEM[] = {
    "..555..",".5wyk5.","5wyyyo5",".5yyo5.","..5o5..","...5..."
  };
  pk_hud(0, 0, -1);
  pk_art(PK_ART(ICON), 3, 1, 0);
  pk_num(13, 2, g.n, LCD5);
  for (int i = 0; i < 3; i++) {
    int filled = i < (g.bonus && g.phase == LAND ? 3 : g.streak % 3);
    pk_art(PK_ART(GEM), pk.w / 2 - 13 + i * 10, 2, filled ? 0 : PK_FLASH(LCD2));
  }
}

static void draw(void) {
  int s = pk_round(g.scroll), ox = pk.w / 2 - pk_round(g.camera);
  int cx = ox + center() + sway(g.n);
  sky(s);
  street(s, ox);
  building(ox, s);
  people(s, ox);
  crane(cx);
  pk_bits_draw(-ox, -s);
  flash(cx);
  tally();
  hud();
}

const PkGame pk_stack_up = {
  "stack-up", "STACK UP", "Press {A} when the floor hangs over the tower.", PK_REMOTE,
  .start = start, .step = step, .draw = draw, .bot = bot
};
