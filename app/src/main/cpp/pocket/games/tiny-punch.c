// TINY PUNCH. Watch the wind-up, slip the glove, punch until the stars go out.
#include "../pocket.h"

enum { BAKER, LIZARD, ROBOT, CAT, KING, FIGHTERS };
enum { GUARD, WIND, SWING, OPEN, COUNT };
enum { LEFT = -1, RIGHT = 1, LOW = 2, HOP = 20, HEARTS = 5, MID = 96, MAT = 118 };
enum { INK = LCD5, BUFFER = 6 };
static const int stamina[] = {12, 14, 16, 18, 20};

static struct Match {
  int round, who, hp, hearts, clean, began;
  int phase, age, length, tick, stop;
  int turn, hand, fake, follow, sweep, missed, perfect;
  int dir, hop, grace, safe, hurt, tired, rest, fist, punch, smack, combo;
  int aimX, aimY, blocked, landed;
  int move, moveBuf, key, keyBuf;
  struct { int x, y, n, life, color, stars; } pop[6];
  int next;
} g;

static int smaller(int a, int b) { return a < b ? a : b; }
static int larger(int a, int b) { return a > b ? a : b; }
static int lap(void) { return g.round / FIGHTERS; }
static int medals(void) {
  int seconds = pk.frame / PK_FPS;
  return (seconds >= 20) + (seconds >= 45) + (seconds >= 80);
}
static int target(void) { return g.sweep ? LOW : -g.hand; }
static int sway(void) {
  int dance = g.who == CAT;
  return pk_round((dance ? 7 : 3) * pk_sin(g.tick * (dance ? .115f : .065f)));
}

static void pose(int phase, int steps) {
  g.phase = phase;
  g.age = 0;
  g.length = steps;
}

static void corner(void) {
  g.who = g.round % FIGHTERS;
  g.hp = stamina[g.who];
  g.clean = 1;
  g.began = pk.frame;
  g.turn = g.combo = g.tired = g.rest = g.punch = g.smack = 0;
  g.missed = g.follow = g.fake = g.sweep = 0;
  g.hand = pk_range(0, 1) ? LEFT : RIGHT;
  pose(GUARD, g.round ? 48 : 57);
  pk_sound(S_SELECT);
}

static void start(void) {
  g = (struct Match){ .hearts = HEARTS };
  corner();
}

static void points(int x, int y, int n, int color) {
  int i = g.next;
  g.next = (i + 1) % 6;
  g.pop[i].x = x;
  g.pop[i].y = y;
  g.pop[i].n = n;
  g.pop[i].life = 28;
  g.pop[i].color = color;
  g.pop[i].stars = 0;
  if (n > 0) pk_add(n);
}

static void knockdown(void) {
  pose(COUNT, 125);
  g.keyBuf = g.moveBuf = 0;
  g.stop = 4;
  pk_sound(S_BOOM);
  pk_buzz(PK_HEAVY);
}

static void wind(void) {
  // Even the return punch of a pair gets its own full warning.
  int extra = g.who == BAKER ? 3 : g.who == LIZARD ? 1 : 0;
  pose(WIND, g.fake ? 19 : 30 + larger(0, extra - lap() * 3));
  pk_sound(S_MOVE);
}

static void attack(void) {
  g.hand = pk_range(0, 1) ? LEFT : RIGHT;
  g.fake = g.who == LIZARD && g.turn == 1;
  g.sweep = g.who == CAT && g.turn % 2 == 1;
  g.follow = g.who == ROBOT ? 1 : g.who == KING ? 1 + g.turn % 2 : 0;
  g.turn++;
  wind();
}

static void contact(void) {
  // One contact frame. Count a slip for five more steps as the feet settle.
  int dodge = (g.hop || g.grace) && g.dir == target();
  int late = g.hop >= HOP - 7;
  g.missed = dodge;
  g.perfect = dodge && late;
  pose(SWING, 8);
  pk_sound(S_WHOOSH);
  if (dodge) {
    int x = MID - g.hand * 52;
    pk_buzz(g.perfect ? PK_MEDIUM : PK_LIGHT);
    if (g.perfect) {
      int i = g.next;
      points(x, 83, 40 + 10 * medals(), GOLD);
      g.pop[i].stars = medals();
      pk_sound(S_COIN);
      pk_burst(x, 81, 8, 1.2f, GOLD, CREAM);
    } else {
      points(x, 83, 10, AQUA);
    }
    // Finish the slip past the end of the glove, even on a very late tap.
    g.hop = smaller(12, larger(8, g.hop));
    return;
  }
  if (g.safe) {
    pk_puff(MID, 87, 6, AQUA);
    return;
  }
  g.clean = 0;
  g.hearts--;
  g.hurt = 25;
  g.safe = 120;
  g.grace = g.hop = g.punch = g.keyBuf = g.moveBuf = 0;
  g.stop = 4;
  pk_burst(MID, 86, 18, 2.1f, CREAM, RED);
  pk_buzz(PK_HEAVY);
  pk_sound(S_HURT);
  points(MID + 39, 87, -1, RED);
  if (!g.hearts) knockdown();
}

static void next_pose(void) {
  switch (g.phase) {
    case GUARD: attack(); break;
    case WIND:
      if (g.fake) {
        g.fake = 0;
        g.hand = -g.hand;
        pk_sound(S_BOUNCE);
        wind();
      } else contact();
      break;
    case SWING:
      if (g.follow) {
        g.follow--;
        g.hand = -g.hand;
        // The king ends both of his combinations with a sweep.
        g.sweep = g.who == KING && !g.follow;
        wind();
      } else if (g.missed) {
        g.combo = 0;
        pose(OPEN, 47 - g.who * 2 - smaller(4, lap() * 2) + g.perfect * 4);
        pk_sound(S_GEM);
      } else {
        pose(GUARD, larger(36, 87 - g.who * 11 - lap() * 9));
      }
      break;
    case OPEN: {
      static const int pause[] = {65, 46, 34, 30, 22};
      int beat = g.who == CAT ? (g.turn % 2 ? -9 : 10) : pk_range(-5, 5);
      pose(GUARD, larger(10, pause[g.who] + beat - lap() * 13));
      break;
    }
    case COUNT:
      if (g.hearts) {
        g.round++;
        corner();
      } else pk_over();
      break;
  }
}

static void jab(void) {
  g.keyBuf = 0;
  g.fist = g.key;
  g.punch = 11;
  g.blocked = g.phase != OPEN || g.combo >= 5;
  g.aimX = MID + sway() + g.fist * (g.blocked ? 17 : 6);
  g.aimY = g.blocked ? 49 : g.fist == RIGHT ? 40 : 59;
  // The glove starts moving on the press. Honour a punch started on the
  // last frame of an opening, even though it travels for two frames.
  if (!g.blocked) g.length = larger(g.length, g.age + 3);
  g.rest = g.fist == RIGHT ? 11 : 9;
}

static void impact(void) {
  int x = g.aimX, y = g.aimY;
  if (g.blocked) {
    // A blocked punch costs recovery time but never takes away a dodge.
    g.tired = smaller(75, g.tired + 32);
    g.rest = 8 + g.tired / 5;
    pk_sound(S_TICK);
    pk_buzz(PK_LIGHT);
    pk_puff(x, y, 4, LCD0);
    return;
  }
  g.smack = 7;
  g.combo++;
  g.hp--;
  g.stop = 3;
  pk_burst(x, y, 10, 1.7f, CREAM, GOLD);
  pk_burst(x, y, 4, 2.4f, AQUA, CREAM);
  pk_sound(S_HIT);
  pk_buzz(g.combo >= 4 ? PK_HEAVY : PK_MEDIUM);
  points(MID + g.fist * 56, 51, 10 * g.combo, GOLD);
  if (g.hp == 0) knockdown();
  else if (g.combo == 5) g.length = g.age + 5;
}

static void count_step(void) {
  if (g.age == 18) {
    int y = g.hearts ? 88 : MAT;
    pk_burst(MID, y - 2, 17, 1.6f, LCD0, CREAM);
    pk_puff(MID, y, 16, CREAM);
    pk_buzz(PK_HEAVY);
    pk_sound(S_HIT);
    if (g.hearts) {
      int bonus = larger(0, 200 - (pk.frame - g.began) / 6);
      points(146, 65, 100 + bonus, GOLD);
      if (g.clean) points(46, 65, 200, AQUA);
    }
  }
  if (g.age == 104 && g.hearts && g.hearts < HEARTS) {
    g.hearts++;
    pk_buzz(PK_LIGHT);
  }
  if (g.age >= 23 && g.age <= 104 && (g.age - 23) % 9 == 0)
    pk_sound(g.age == 104 ? (g.hearts ? S_WIN : S_BOOM) : S_TICK);
}

static void step(const PkPad *p) {
  // Try on this step, then for six more. Hit stop doesn't eat the buffer.
  if (g.phase != COUNT) {
    if (p->pressed & (PK_LEFT | PK_RIGHT | PK_DOWN)) {
      g.move = p->pressed & PK_DOWN ? LOW : p->pressed & PK_LEFT ? LEFT : RIGHT;
      g.moveBuf = BUFFER + 1;
    }
    if (p->pressed & (PK_A | PK_B)) {
      g.key = p->pressed & PK_A ? RIGHT : LEFT;
      g.keyBuf = BUFFER + 1;
    }
  }
  if (g.safe) g.safe--;
  if (g.stop) { g.stop--; return; }
  g.tick++;
  pk_bits_step();
  for (int i = 0; i < 6; i++) if (g.pop[i].life) g.pop[i].life--;
  if (g.smack) g.smack--;
  if (g.hurt) g.hurt--;
  if (g.tired) g.tired--;
  if (g.rest) g.rest--;
  if (g.landed) g.landed--;
  if (g.punch && !--g.punch) {
    pk_puff(MID, MAT, 3, CREAM);
    g.landed = 3;
  }
  if (g.grace) g.grace--;
  if (g.hop && !--g.hop) {
    pk_puff(MID, MAT, 5, CREAM);
    g.grace = 5;
  }
  if (g.moveBuf && !g.hop && !g.hurt) {
    g.moveBuf = g.punch = 0;
    g.dir = g.move;
    g.hop = HOP;
    pk_sound(S_BOUNCE);
    pk_puff(MID, MAT, 4, LCD2);
  }
  if (++g.age >= g.length) next_pose();
  if (g.phase == COUNT) { count_step(); return; }
  // A jab queued on the way back from a slip goes straight into the opening.
  int close = g.phase == SWING && g.missed && !g.follow && g.length - g.age <= BUFFER;
  if (g.punch == 9) impact();
  if (g.keyBuf && !g.rest && !g.hurt && !g.hop && !close && g.phase != COUNT) jab();
  if (g.moveBuf) g.moveBuf--;
  if (g.keyBuf) g.keyBuf--;
}

static void bot(PkPad *p) {
  // React to the visible cues with some variation in hand speed.
  int seen = g.tick - g.age;
  if (g.phase == WIND) {
    int reaction = 16 + (seen * 7 + seen / 11) % (g.round < 2 ? 14 : 17);
    if (g.age == reaction) p->keys = target() == LOW ? PK_DOWN : target() == LEFT ? PK_LEFT : PK_RIGHT;
  } else if (g.phase == OPEN && !g.stop) {
    int beat = g.age - 6 - seen % 5;
    if (beat >= 0 && !(beat % 11)) p->keys = ((beat / 11 + seen) & 1) ? PK_B : PK_A;
  }
}


// The fans are a shade lighter in the balcony. The front row can raise its fists.
static const char *const FAN[] = {
  "...44444...", "..4333334..", ".433333334.", ".432222234.",
  "44324242344", "42324242324", ".422222224.", "..4224424..",
  ".434222434.", "43334443334", "43233333234", "44333333344"
};
static const char *const CAP[] = {
  "....44.....", "..442244...", ".422222344.", "43333333334",
  "44444444444", "4324224234.", "43242242234", ".322332233.",
  "..4333334..", ".443222344.", "43334443334", "43233333334"
};
static const char *const FIST[] = {
  ".444.", "42224", "42234", "43334", ".434.", ".434.", ".434."
};
static const char *const LAMPS[] = {
  "..33333333333333333333333333333..",
  ".3222222222222222222222222222223.",
  "434444444444444444444444444444434",
  "443111344311134431113443111344344",
  "431000134100013410001341000134444",
  "430000034000003400000340000034444",
  "431000134100013410001341000134444",
  "443111344311134431113443111344344",
  ".4444444444444444444444444444444.",
  "...344444444444444444444444443..."
};
static const char *const POST[] = {
  "...44444...", "..4001114..", "..4222234..", ".444444444.",
  "4waaaabbbn4", "4aabbbbnnn4", "4abbbbbnnn4", "4abbbbbnnn4",
  "4abbbbbnnn4", ".4bbbbnnn4.", ".4nnnnnnn4.", "..4001124..",
  "..4222234..", ".444444444.", "4waaaabbbn4", "4abbbbbnnn4",
  "4abbbbbnnn4", "4abbbbbnnn4", "4abbbbbnnn4", ".4bbbbnnn4.",
  ".4nnnnnnn4.", "..4001124..", "..4222234..", ".444444444.",
  "4waaaabbbn4", "4abbbbbnnn4", "4abbbbbnnn4", "4abbbbbnnn4",
  "4abbbbbnnn4", ".4bbbbnnn4.", ".4nnnnnnn4.", "..4112234..",
  "..4122234..", ".433333334.", ".422222234.", ".444444444."
};
// A pair of winged stars printed on the canvas in perspective.
static const char *const WING[] = {
  "11111111111111111111111111...................",
  ".11111111111111111111111111..................",
  "...1111111111111111111111111.................",
  ".............................................",
  "........111111111111111111111................",
  "..........11111111111111111111...............",
  "............1111111111111111111..............",
  ".............................................",
  ".................111111111111111.............",
  "...................11111111111111............",
  ".....................1111111111111..........."
};
static const char *const SEAL[] = {
  ".............11.............", "............1111............", "...........111111...........",
  "..........11111111..........", ".........1111111111.........", "1111111111111111111111111111",
  "..111111111111111111111111..", "....11111111111111111111....", "......1111111111111111......",
  "........111111111111........", ".......11111111111111.......", "......1111111..1111111......",
  "......11111......11111......", ".....111............111.....", "....11................11...."
};

static void glint(int x, int y, int r, int color) {
  pk_box(x - r, y, r * 2 + 1, 1, color);
  pk_box(x, y - r, 1, r * 2 + 1, color);
}

static void stadium(void) {
  pk_clear(LCD4);
  for (int side = -1; side <= 1; side += 2) {
    int x = MID + side * 60;
    for (int i = 0; i < 19; i++) {
      pk_box(x - 13 - i / 2 + i * -side, 21 + i, 27 + i, 1, LCD3);
      pk_box(x - 8 + i * -side, 21 + i, 10 + i / 3, 1, LCD2);
      pk_box(x + 6 + i * -side, 21 + i, 2, 1, LCD2);
    }
    pk_art(PK_ART(LAMPS), x - 16, 11, side > 0);
  }
  for (int i = 0; i < 24; i++) {
    int x = i * 8 + 2, y = 28 + (i * 3 % 5) - (g.tick / 20 + i) % 2;
    pk_box(x - 1, y + 1, 6, 8, LCD4);
    pk_box(x, y, 4, 5, LCD3);
    pk_box(x - 1, y + 1, 6, 3, LCD3);
    pk_dot(x + 1, y + 2, LCD4);
    pk_dot(x + 3, y + 2, LCD4);
  }
  pk_box(0, 36, PK_W, 33, LCD3);
  for (int row = 0; row < 2; row++) {
    for (int i = -1; i < 18; i++) {
      int x = i * 12 + 6 * row;
      int beat = (g.tick / (g.phase == COUNT ? 5 : 10) + (i + 3) * 3 + row) % 8;
      int y = 35 + row * 13 - (beat < 2 ? 2 : beat < 4) - (i & 1);
      pk_art((i + row * 2) % 3 ? PK_ART(FAN) : PK_ART(CAP), x, y, (i & 1));
      if (beat < 3 || g.phase == COUNT) pk_art(PK_ART(FIST), x - 2 + (i & 1) * 10, y - 1 + beat % 3, 0);
    }
  }
  if (g.tick % 55 < 5)
    glint(14 + (g.tick / 55 * 69) % 165, 32 + g.tick / 55 % 3 * 7, 2, LCD0);

  pk_box(0, 60, PK_W, 10, LCD4);
  pk_box(0, 70, PK_W, 58, LCD0);
  pk_box(0, 71, PK_W, 5, LCD1);
  for (int i = 0; i < 3; i++) {
    int y = 42 + i * 10;
    pk_box(0, y, PK_W, 4, LCD4);
    pk_box(0, y + 1, PK_W, 1, LCD0);
    pk_box(0, y + 2, PK_W, 1, LCD2);
    for (int j = 0; j < 4; j++) {
      int x = 42 + j * 35;
      pk_box(x, y, 4, 4, LCD3);
      pk_box(x + 1, y, 2, 3, LCD1);
    }
  }
  for (int f = 0; f <= 1; f++) {
    int x = f ? 171 : 20, dir = f ? 1 : -1;
    for (int y = 70; y < 128; y++) {
      int w = 33 - (y - 70) / 2;
      pk_box(f ? PK_W - w : 0, y, w, 1, LCD1);
      pk_box(f ? PK_W - w + 5 : w - 7, y, 2, 1, LCD2);
    }
    for (int i = 0; i < 3; i++) {
      int y = 42 + i * 10;
      for (int j = 0; j < 23; j++) {
        int dx = x + dir * j, dy = y + j * (7 + i * 3) / 10;
        pk_box(dx, dy, 1, 6, LCD4);
        pk_dot(dx, dy + 1, LCD0);
        pk_box(dx, dy + 2, 1, 2, LCD1);
      }
    }
    pk_art(PK_ART(POST), x - 5, 37, 0);
    pk_art(PK_ART(WING), f ? 128 : 19, 100, f);
    pk_art(PK_ART(SEAL), f ? 114 : 50, 99, f);
  }
  pk_box(0, 124, PK_W, 1, LCD1);
  pk_box(0, 126, PK_W, 2, LCD2);
  for (int x = 0; x < PK_W; x += 12) pk_box(x, 126, 7, 1, LCD1);
}

static void shadow(int x, int y, int r) {
  pk_box(x - r, y - 1, 2 * r, 3, LCD1);
  pk_box(x - r + 5, y - 2, 2 * r - 10, 5, LCD1);
  pk_box(x - r + 3, y - 1, 2 * r - 6, 3, LCD2);
  pk_box(x - r / 2, y - 1, r, 2, LCD3);
}


// Our corner. The head, scarf and hands follow the feet by different amounts.
static const char *const HAIR[] = {
  ".....55....5....", "..55.5n5555n5...", "...55nbbnnbn555.",
  "..5nbbaabnnnn5..", ".5nbbnnnnbnnnn5.", ".5nbnnnnnnnn5n5.",
  ".5nnnnn5nnn5555.", "55nn5nnnn5555555", "5s555n55555555s5",
  "5sk5555555555ks5", ".5s5k5555555ks5.", "..55sskkkkks55..",
  "....55555555...."
};
static const char *const VEST[] = {
  "....55555555....", "..55sskkkkkk55..", ".5ss5aaaaaa5ss5.",
  ".5sk5abbbbn5sk5.", ".5sk5byyynb5kk5.", "..55bbnyybb555..",
  "...5abyybbbn5...", "...5bbbyynnn5...", "...5nbbynnnn5...",
  "...5nnynnnnn5...", "...5555555555...", "..5wwwwwwwww05..",
  "..500000000015..", "..555555555555.."
};
static const char *const SCARF[] = {
  "....55555.................",
  "..55rrrrr5555555555555555.",
  ".5rrrddrrrrrrrrrrrrrrrrd5.",
  "5rddd55dddddddddddddddd5..",
  "55555..5555rr5555555555...",
  "........5rrdd5............",
  ".......5rddd5.............",
  ".......55555.............."
};
static const char *const TAIL[] = {
  "..........................",
  "........55555555555555555.",
  ".......5rrrrrrrrrrrrrrrd5.",
  ".55..55rrrddddddddddddd5..",
  "5rr55rrrdd55rr555555555...",
  "5rrrrrdd55.5dd5...........",
  ".5dddd55....5d5...........",
  "..5555.......5............"
};
static const char *const SHOES[] = {
  "..555555555555..", "..5abbbbbbbbn5..", ".5abbbnnnbbbnn5.",
  ".5abbnn55bbnnn5.", ".5nnnn5..5nnnn5.", "..5ss5...5ssk5..",
  "..5kk5....5kk5..", ".5ww05....5ww05.", ".5nbn5....5nbn5.",
  "5abbn5....5nbbn5", "555555....555555"
};
static const char *const STEP[] = {
  "..555555555555..", ".5ababbbbbbbn5..", ".5abbnnnnbbbbn5.",
  "5abnnn555bbnnn5.", "5nnnn5..5nnnnn5.", ".5skk5...555k5..",
  ".5ww05...5ww05..", ".5nnn5...5nbbn5.", "5abbn5....55555.",
  "500005..........", "555555.........."
};
static const char *const CROUCH[] = {
  "..555555555555..", ".5abbbbbbbbbnn5.", "5abbnnnnnnbbnnn5",
  "5nnn55555555nnn5", ".5ss5......5ss5.", ".5ww5......5ww5.",
  "5abn5......5nbn5", "55555......55555"
};
static const char *const GOLD_MITT[] = {
  "...5555..", "..5wyyy5.", ".5wwyyyo5", ".5wyyyyo5", "5y5yyyoo5",
  "5yy5yooo5", ".5yooo55.", "..55555..", "..5ww05..", "..50015..", "...555..."
};
static const char *const DOWNED[] = {
  "...................5555555......", "........5555555..55nbbbnn55.....",
  "...55555aabbbbb55nbbnnnnn5n5....", "..5bbnn5bbbyybn5nbnnn5555555....",
  ".5nnn555nnynnnn5nnnn5555ss555...", "5ww05..55555555d5555555sks5555..",
  "5nbb555sssss55rrrrd5555555555...", "5nn55skkkssssk55555dddd5555.....",
  "555555555555555....55555........"
};
static const char *const SWEAT[] = {
  "..5..", ".5a5.", ".5a5.", "5wab5", "5aab5", ".555."
};

static void little_hand(int x, int y, int end, int top, int side) {
  // A bent elbow under the guard straightens as the glove rises.
  int elbow = end + side * (top < y - 10 ? 2 : 0), h = (y + top) / 2 + 4;
  for (int pass = 0; pass < 2; pass++) {
    int wide = pass ? 1 : 2;
    for (int i = -wide; i <= wide; i++) {
      int c = pass ? (i == 1 ? BROWN : SKIN) : INK;
      pk_line(x + i, y, elbow + i, h, c);
      pk_line(elbow + i, h, end + i, top + 4, c);
    }
  }
  pk_art(PK_ART(GOLD_MITT), end - 4, top - 5, side == LEFT ? PK_FLIP_X : 0);
}

static void boxer(void) {
  int down = !g.hearts && g.phase == COUNT;
  int victory = g.hearts && g.phase == COUNT && g.age >= 18;
  int bob = g.tick / 7 % 4;
  int dir = g.dir == LOW ? 0 : g.dir;
  int slip = smaller(4, smaller(HOP + 1 - g.hop, g.hop));
  int up = g.hop && dir ? slip : 0;
  int duck = g.hop && !dir ? slip : 0;
  static const int reach[] = {0, 1, 2, 4, 6, 8, 9, 10, 10, 10, 7, 3};
  int hit = reach[g.punch];
  int foot = MAT - (pk.demo ? 10 : 0);
  int x = MID + up * dir * 5 - g.hand * smaller(8, g.hurt);
  int jump = (foot - g.aimY - 38) * hit / 10;
  if (hit) x += (g.aimX - MID - g.fist * 10) * hit / 10;
  if (victory) {
    jump = larger(0, pk_round(6 * pk_sin((g.age - 18) * .24f)));
    x += smaller(43, 2 * (g.age - 18));
  }
  int y = foot - up - jump + smaller(4, g.hurt);
  int lean = dir * up + (g.hurt ? -g.hand * 3 : 0);
  int back = x + lean, shoulders = y - 21 + (bob == 0) + duck * 2 + (g.landed ? 2 : 0);
  int chin = shoulders - 2 + (bob == 1) + duck;
  shadow(x, foot + smaller(4, g.hurt), 14 - smaller(4, jump / 5));
  if (down && g.age >= 18) {
    pk_art(PK_ART(DOWNED), MID - 16, foot - 8, 0);
    pk_art(PK_ART(GOLD_MITT), MID + 12, foot - 8, 0);
    return;
  }
  if (g.safe && !g.hurt && (g.tick / 6) % 3 != 0) {
    glint(x - 16, chin + g.tick % 18, 2, BLUE);
    glint(x + 15, chin + 12 - g.tick % 18, 2, AQUA);
  }
  if (up) {
    for (int i = 0; i < 3; i++)
      pk_box(x - dir * 19 - 4 - i * 2, chin + 6 + i * 4, 5 + i * 3, 1, LCD2);
  }
  if (hit >= 5) {
    int trail = g.fist * 7;
    pk_box(x + trail, y + 1, 1, smaller(11, jump), CREAM);
    pk_box(x - trail, y + 3, 1, smaller(7, jump), CREAM);
  }
  int stride = up || jump || bob == 2 || g.hurt;
  int crouch = duck || g.landed;
  pk_art(crouch ? PK_ART(CROUCH) : stride ? PK_ART(STEP) : PK_ART(SHOES),
         x - 8, y - (crouch ? 8 : 11), (up ? dir < 0 : g.tick / 14 % 2));
  pk_art(PK_ART(VEST), back - 8, shoulders - 2, 0);
  int hair = back + lean / 2 - 8;
  for (int i = -1; i <= 1; i++)
    pk_art(PK_ART(HAIR), hair + i, chin - 12, PK_FLASH(CREAM));
  pk_art(PK_ART(HAIR), hair, chin - 11, 0);
  int flip = up ? dir < 0 : g.fist == LEFT && hit;
  pk_art(g.tick / 8 % 2 ? PK_ART(SCARF) : PK_ART(TAIL),
         back - (flip ? 3 : 23), chin - 2, flip);
  for (int side = -1; side <= 1; side += 2) {
    int dy = victory ? -16 : g.hurt ? 3 : -2 + side * (bob - 1);
    int gx = back + side * (g.hurt ? 14 : 11), gy = shoulders + dy;
    if (g.fist == side && hit) {
      gx += (g.aimX - gx) * hit / 10;
      gy += (g.aimY + 2 - gy) * hit / 10;
    }
    little_hand(back + side * 6, shoulders + 3, gx, gy, side);
  }
  if (g.tired > 10) pk_art(PK_ART(SWEAT), back + 9, chin - 13 + g.tick % 7, 0);
}

// The brows are painted over the eyes. All five faces share an eye line.
static const char *const CHEF[] = {
  "............55555555............",
  ".....5555.55wwwwwwww55.5555.....",
  "...55wwww5wwwwwwwwwwww5wwww55...",
  "..5wwwwwwwwwwwwwwwwwwwwwwwww05..",
  ".5wwwwwwwwwwwwwwwwwwwwwwwwwww05.",
  ".5wwwwwwwwwwwwwwwwwwwwwww0www05.",
  ".5wwwwww0wwwwwwwwwwwwwww00ww005.",
  "..5wwww00wwwwww0wwwwww00000015..",
  "...55w000wwww000wwwww00000155...",
  ".....5000000000000000000015.....",
  ".....5wwwwwwwwwwwwwwwwww015.....",
  ".....5wwwwwwwwwwwwwwww00015.....",
  ".....5000000000000000000015.....",
  ".....5555555555555555555555.....",
  "....5kkkssssssssssssssskkkk5....",
  "....5kkssssssssssssssssskkk5....",
  "...55kssssssssssssssssssssk55...",
  "..5sk5ssssssssssssssssssss5ks5..",
  "..5ss5ssssssssssssssssssss5ss5..",
  "..5ks5ssssssssssssssssssss5sk5..",
  "...55sssssssskkkkkkssssssss55...",
  "....5sspppsskwsssooksspppss5....",
  "....5ssssss5ksssoook5sssssk5....",
  "....5sk55kkk5oooooo5kkk55sk5....",
  "...5kk5kkkkkk555555kkkkkk5kk5...",
  "...5kkkkkkk5555555555kkkkkkk5...",
  "....55kk555wwwwwwwwww555kk55....",
  ".....555ksk5555555555ksk555.....",
  ".......5kssssskkkksssskk5.......",
  "........55ksssssssssskk5........",
  "..........55kkkkkkkk55..........",
  "............55555555............"
};
static const char *const GECKO[] = {
  "..................55............",
  "................55y5............",
  "...............5yy5...55........",
  ".............55yyy5555y5........",
  "............5yyyoyyyyy5.........",
  "...........5yyooyyyyoo5.........",
  ".........555555555555555........",
  ".......55aaaggggggggggg55.......",
  "......5aaagggggggggggggg45......",
  ".....5agggaagggggggggggg445.....",
  ".....5agggggggggggggggggg45.....",
  "..55.5gggggggggggggggggggg5.55..",
  ".5yy5gggggggggggggggggggggg5yy5.",
  ".5oyo5gggggggggggggggggggg5oyo5.",
  "..5yo5gggggggggggggggggggg5yo5..",
  "..5oo5gggggggggggggggggggg5oo5..",
  ".5yyy5gggggggggggggggggggg5yyy5.",
  ".5yoo5gggggggggggggggggggg5ooy5.",
  "..5oo5gggggggggggggggggggg5oo5..",
  "...55gaaggggggggggggggggggg55...",
  "...5gaagggggg555555gggggggg45...",
  "...5gggg55555aaaggg55555ggg45...",
  "...5gg55ggggg5gggg5ggggg55g45...",
  "....55gggggggggggggggggggg55....",
  "....5gg555gggggggggggg555g45....",
  "....5gyy5w555555555555w5yy45....",
  ".....5yy5w555555555555555y5.....",
  "......5yy55pppppppppp55yy5......",
  ".......5yyy5555555555yyo5.......",
  "........55yyyyyyyyyyyoo5........",
  "..........55oooooooo55..........",
  "............55555555............"
};
static const char *const DROID[] = {
  "..............5555..............",
  ".............5waaa5.............",
  ".............5aaab5.............",
  "..............5555..............",
  "...............55...............",
  "...............55...............",
  "......55555555555555555555......",
  ".....5wwwwwwwwwwwwwwwwaaab5.....",
  "....5w00000000000000000aaab5....",
  "....5w0nn0000000000000nnabb5....",
  "....5w0nb00000bbbb0000nbabb5....",
  "....5w00000000aaaa000000abb5....",
  ".5555waaaaaaaaaaaaaaaaaaabb5555.",
  "5aab5ab555555555555555555ba5abn5",
  "5abb5a55555555555555555555b5bbn5",
  "5abn5a55555555555555555555b5bnn5",
  "5abn5a55555555555555555555b5bnn5",
  "5abn5a55555555555555555555b5bnn5",
  "5abn5a55555555555555555555b5bnn5",
  "5abn5a55555555555555555555b5bnn5",
  "5bbn5a55555555555555555555b5nnn5",
  ".5555ab555555555555555555bb5555.",
  "....5baaabbbbbbbbbbbbbbbbbb5....",
  "....5bb555555555555555555bn5....",
  "....5bn5ww5ww5wwww5ww5ww5bn5....",
  "....5bn5aa5aa5aaaa5aa5aa5bn5....",
  "....5bn500500500005005005bn5....",
  ".....5b555555555555555555n5.....",
  "......5bbbbbbbbbbbbbbbbbn5......",
  ".......5nnnnnnnnnnnnnnnn5.......",
  "........5555555555555555........",
  "..........5nnnnnnnnnn5.........."
};
static const char *const KITTY[] = {
  "................................",
  "................................",
  "................................",
  "...55......................55...",
  "..5oo55..................55oo5..",
  "..5yooo55......5.55....55oook5..",
  "..5yossoo55...5o5o5..55oossok5..",
  "..5yoppssoo555yooo555oossppok5..",
  "..5yopppoyyyyyyooooooooopppok5..",
  "..5yopoyyyokkoookkookkoooppok5..",
  "..5yooyyyoookkoookookoooooook5..",
  "..5yoyyyoooookooooookoooooook5..",
  "...5yoyyoooooooooooooooooook5...",
  "...5yyoooooooooooooooooooooo5...",
  "...5yoooooooooooooooooooooook5..",
  "...5yoooooooooooooooooooooook5..",
  "...5oooooooooooooooooooooooook5.",
  "...5oooooooooooooooooooooooook5.",
  "..5okkooooooooooooooooooookkok5.",
  "..5oookooooooooooooooooookoook5.",
  "..5okkoooooowwwwwwwwooooookkok5.",
  "..5ooooowwwww555555wwwwwwwooo5..",
  "555555wwwwwwww5pp5wwwwwwww555555",
  "..5oowww5wwwwww55wwwwww5wwwko5..",
  ".55555wwwwwwww5ww5wwwwwwww55555.",
  "....5k555ww5555555555ww555k5....",
  "...55.5kwwww555ww555wwwwk5.55...",
  "......55kwwwww5555wwwwwk55......",
  "........55wwwwwwwwwwww55........",
  "..........550000000055..........",
  "............55555555............",
  "................................"
};
static const char *const CROWN[] = {
  "...............55...............",
  "......55......5yy5......55......",
  ".....5yy5.....5wo5.....5yy5.....",
  ".....5wo5....5yyyyo5...5wo5.....",
  "......5yy5..5yyyyyy5..5yy5......",
  "......5wyy55yyywwyyy55yyo5......",
  "......5wyyyyyywppwyyyyyyo5......",
  "......5oyyyyyywppwyyyyyoo5......",
  "......5oooooooooooooooooo5......",
  ".....5wwyyyyyyyyyyyyyyyyyo5.....",
  ".....5555555555555555555555.....",
  "....5agggggggg4444gggggggg45....",
  "...5agggggggggg44ggggggggg445...",
  "...5agggggggggggggggggggggg45...",
  "...5ggggggggggggggggggggggg45...",
  "...5ggggggggggggggggggggggg45...",
  "...5ggggggggggggggggggggggg45...",
  "...5ggggggggggggggggggggggg45...",
  "...5ggggggggggggggggggggggg45...",
  "...5gggggg55555gg55555ggggg45...",
  "..5gggg555aaaag55ggggg555ggg45..",
  ".5ggg55aggggggggggggggggg55gg45.",
  ".5gg5aaggg55gggggggg55gggg45g45.",
  "5gg5aggggg55gggggggg55ggggg45445",
  "5gg5ggggggggggggggggggggggg45445",
  "5gg45555555555555555555555554445",
  ".5g5ww555www55555555www555ww545.",
  ".545ww5555w5555555555w5555ww545.",
  "..5y5w5555555ww55ww5555555w5y5..",
  "...5yy55555555555555555555yy5...",
  "....55yyyyyyyyyyyyyyyyyyyy55....",
  "......55555555555555555555......"
};

static PkArt head(void) {
  switch (g.who) {
    case BAKER: return PK_ART(CHEF);
    case LIZARD: return PK_ART(GECKO);
    case ROBOT: return PK_ART(DROID);
    case CAT: return PK_ART(KITTY);
    default: return PK_ART(CROWN);
  }
}

static const char *const CROSS[] = {
  "55...55", ".55.55.", "..555..", ".55.55.", "55...55"
};
static const char *const BROW[] = {
  "555......", ".55555...", "...555555", "......555"
};
static const char *const EYELID[] = {
  "..5555.", ".5wwww5", "5wwwww5", "5wwwww5", ".55555."
};

static void face(int x, int y) {
  pk_art(head(), x - 16, y, 0);
  for (int side = -1; side <= 1; side += 2) {
    int left = x + 5 * side - 3;
    int top = y + 16;
    int flip = side == RIGHT;
    int robot = g.who == ROBOT;
    int color = robot ? AQUA : INK;
    if (g.smack || (!g.hp && g.phase == COUNT)) {
      pk_art(PK_ART(CROSS), left, top, PK_FLASH(color));
    } else if (g.phase == OPEN || (g.phase == GUARD && (g.tick + 56) % 125 < 6)) {
      pk_box(left, top + 2, 7, 2, color);
      pk_box(left - side, top + 1, 3, 1, color);
    } else {
      int looking = g.phase == WIND ? g.hand : g.hop && g.dir != LOW ? g.dir : 0;
      int pupil = left + 2 + looking;
      if (!robot) pk_art(PK_ART(EYELID), left, top, flip);
      int c = g.phase == WIND ? RED : color;
      pk_box(pupil, top + 1, 3, 3, c);
      pk_dot(pupil, top + 1, CREAM);
      if (robot) pk_box(left, top, 7, 1, c);
    }
    int raised = g.phase == WIND && side == g.hand;
    pk_art(PK_ART(BROW), left - 1, top - 3 - raised, flip | PK_FLASH(color));
  }
}


// a, b, n are the three shades of leather. The sleeves and boots use the
// same team colours. s and k are the two shades of the fighter's skin.
static const int kit[FIGHTERS][5] = {
  { AQUA, BLUE, NAVY, SKIN, BROWN },
  { CREAM, GOLD, BROWN, LEAF, LCD4 },
  { AQUA, BLUE, NAVY, AQUA, BLUE },
  { CREAM, PLUM, BROWN, ORANGE, BROWN },
  { CREAM, GOLD, ORANGE, LEAF, LCD4 }
};

static void gear(PkArt art, int x, int y, int flip, int hot) {
  const int *p = kit[g.who];
  int w = pk_art_w(art);
  for (int j = 0; j < art.h; j++) {
    const char *line = art.rows[j];
    for (int i = 0; line[i]; i++) {
      int c;
      switch (line[i]) {
        case '.': continue;
        case 'a': c = hot ? GOLD : p[0]; break;
        case 'b': c = hot ? RED : p[1]; break;
        case 'n': c = hot ? WINE : p[2]; break;
        case 's': c = p[3]; break;
        case 'k': c = p[4]; break;
        case 'w': c = CREAM; break;
        case 'y': c = GOLD; break;
        case 'o': c = ORANGE; break;
        default: c = line[i] - '0'; break;
      }
      pk_dot(x + (flip ? w - 1 - i : i), y + j, c);
    }
  }
}

static const char *const GLOVE[] = {
  "......55555555......",
  "....55wwaaaabb55....",
  "...5wwwabbbbbbbn5...",
  "..5wwaabbbbbbbbbn5..",
  "..5waabbbbbbbbbbn5..",
  ".5waabbbbbbbbbbbbn5.",
  ".5aabbbbbbbbbbbbbn5.",
  ".5abbbbbbbbbbbbbnn5.",
  ".5abbbbbbbbbbbbnnn5.",
  ".5bbbbbbbbbbbb55555.",
  ".5bbbbbbbbbbn5wwab55",
  ".5bbbbbbbbbn5aabbbn5",
  "..5bbbbbbnnn5abbbbn5",
  "..5bbbbnnnn5abbbbnn5",
  "...5nnnnnnn5bbbbnn5.",
  "...5nnnnnnnnnbbnnn5.",
  "....555nnnnnnnn555..",
  "....5ww55555555w5...",
  "....5wwwwwwww0015...",
  "....50005aa500115...",
  "....50005bb501115...",
  ".....51155551115....",
  ".....55555555555...."
};
static const char *const RIGHT_GLOVE[] = {
  "......55555555......",
  "....55wwaaaabb55....",
  "...5wwwabbbbbbbn5...",
  "..5wwaabbbbbbbbbn5..",
  "..5waabbbbbbbbbbn5..",
  ".5waabbbbbbbbbbbbn5.",
  ".5aabbbbbbbbbbbbbn5.",
  ".5abbbbbbbbbbbbbnn5.",
  ".5bbbbbbbbbbbbbbnn5.",
  ".55555bbbbbbbbbnnn5.",
  "55wwaa5bbbbbbbnnnn5.",
  "5waabbb5bbbbbnnnnn5.",
  "5aabbbn5bbbnnnnnn5..",
  "5abbbbn5bnnnnnnnn5..",
  ".5bbbnn5nnnnnnnn5...",
  ".5nnnnnnnnnnnnnn5...",
  "..555nnnnnnnn555....",
  "...5ww55555555w5....",
  "...5wwwwwww00015....",
  "...50005aa500115....",
  "...50005bb501115....",
  "....51155551115.....",
  "....55555555555....."
};
static const char *const STRAIGHT[] = {
  ".......555555555555.......",
  ".....55wwwaaaabbbbb55.....",
  "....5wwwwaabbbbbbbbbn5....",
  "...5wwwaabbbbbbbbbbbbn5...",
  "..5wwaabbbbbbbbbbbbbbbn5..",
  ".5wwaabbbbbbbbbbbbbbbbn5..",
  ".5waabbbbbbbbbbbbbbbbbbn5.",
  "5waabbbbbbbbbbbbbbbbbbbn5.",
  "5waabbbbbbbbbbbbbbbbbbbn5.",
  "5aabbbbbbbbbbbbbbbbbbbnn5.",
  "5aabbbbbbbbbbbbbbbbbbnnn5.",
  "5abbbbbbbbbbbbbbbbbbnnnn5.",
  "5bbbbbbbbbbbbbbbbbnnnnnn5.",
  "5bbbbbbbbbbbbbbbnnnnnnnn5.",
  ".5bbbbbbbbbbbnnnnnnnnnn5..",
  ".5bbbbbbbbnnnnnnnnn555555.",
  "..5nnnnnnnnnnnnnn55waabbb5",
  "..5nnnnnnnnnnnn55abbbbbbn5",
  "...5nnnnnnnnn55bbbbbbbbnn5",
  "....555555555bbbbbbbbnnn5.",
  ".....5nnnnnnnbbbbbnnnn55..",
  "......55nnnnnnnnnnnn55....",
  "........555555555555......"
};
static const char *const SHOULDER[] = {
  "......5555555.....", "....55wwwww0055...", "...5wwww00000005..",
  "..5www00000000115.", ".5ww0000000000115.", ".5w00000000001115.",
  "5w000000000011115.", "50000000000111115.", "5000000011111115..",
  "500011115555555...", "51115555sssskk5...", ".555ssssssskkk5...",
  ".5sswsssssskkk5...", ".5swssssssskkk5...", ".5sssssssskkkk5...",
  ".5sssssssskkk5....", "..5sssssskkk5.....", "...55ssskk55......",
  ".....55555........"
};
static const char *const ARMOR[] = {
  "....5555555555....", "..55wwaaaaaaab55..", ".5waaaaaaaaaabb5..",
  ".5abbbbbbbbbbbn5..", "5abbbbbbbbbbbbn5..", "5abbbbbbbbbbbnn5..",
  "5bbbbbbbbbbbnnn5..", "5bbbbbbbbbbnnn5...", "5bbbbbbnnnnnn5....",
  ".5nnnnn555555.....", ".555555sssssk5....", ".5sswsssssssk5....",
  ".5swssssssskk5....", ".5ssssssssskk5....", ".5sssssssskkk5....",
  "..5ssssssskk5.....", "...5sssskkk5......", "....5555555......."
};
static const char *const SHIRT[] = {
  "........5555555555",
  ".....555sskkkkkkss",
  "...55aa5ssskkkkkks",
  "..5wwaa55ssskkkkss",
  "..5wwwaa55555kksss",
  ".5wwwwaa00bbb55555",
  ".5wwwwwa0000bbbbbn",
  ".5wwwwww0000000000",
  "5wwwwwww0000000000",
  "5wwwwww00000000000",
  "5wwwwww00000000000",
  "5wwwww000050000000",
  "5wwwww000555000000",
  "5wwww0000050000000",
  ".5ww00000000000000",
  ".50000000000000000",
  ".50000000000000000",
  ".51000000050000000",
  "..5100000555000000",
  "..5110000050000000",
  "..5111000000000000",
  "...511110000000000",
  "...511111111000000",
  "....55555555555555"
};
static const char *const SINGLET[] = {
  "........5555555555",
  ".....555sskkkkkkss",
  "...55ss5sssskkkkkk",
  "..5ssss55sssssskkk",
  "..5sssss55ssssssss",
  ".5ssssssaa55ssssss",
  ".5ssssssbaa555ssss",
  ".5ssssssbbaa005555",
  "5kssssssbbbaa00nnn",
  "5ksssssbbbbbaa0000",
  "5kksssbbbbbbbaaaaa",
  "5kkssnbbbbbbbbbbbb",
  "5kkknnbbbbbbbbbbbb",
  "5knnnbbbbbbbbbbbbb",
  ".5nnbbbbbbbbbbbbbb",
  ".5nnbbbbbbbbbbbbbb",
  ".5nbbbbbbbbbbbbbbb",
  ".5nbbbbbbbbbbbbbbb",
  "..5nbbbbbbbbbbbbbb",
  "..5nnbbbbbbbbbbbbb",
  "..5nnnbbbbbbbbbbbb",
  "...5nnnnbbbbbbbbbb",
  "...5nnnnnnnnnnnnnn",
  "....55555555555555"
};
static const char *const TRUNKS[] = {
  "..5555555555555555", "..5naaaaaaaaaaaaaa", "..5nbbbbbbb5555555",
  "..5nbbbbbbb5wyyyyy", "..5nnnnnnnn5yyoooo", ".55555555555555555",
  ".5abbbbbbbbbbbbbbb", ".5aabbbbbbbbbbbbbb", ".5aabbbbbbbbbbbbbn",
  "5waabbbbbbbbbbbnn5", "5waabbbbbbbbbnnn5.", "5aabbbbbbbnnnn55..",
  ".5555555555555...."
};
static const char *const BOOT[] = {
  ".....555555555..", "....5sssssssk5..", "....5sssssskk5..", "....5kkkkkkk5...",
  "...5555555555...", "...5wwwwww005...", "...5000000115...", "..5aaaaaaaaa5...",
  "..5abbwwbbbn5...", "..5abbbbbbnn5...", ".5waawwwbnnn5...", "5waaabbbnnnn5...",
  "5abbbnnnnnnn5...", "5wwww00000015...", ".55555555555...."
};
static const char *const GEM[] = {
  "....55....", "...5ww5...", "..5waab5..", ".5waaaab5.", "5waaaabbn5",
  "5baabbbnn5", ".5bbbnnn5.", "..5bnnn5..", "...5nn5...", "....55...."
};
static const char *const BOW[] = {
  "55555......55555", "5waaa55..55aaab5", "5aabbb5555bbbbn5",
  "5abbbb5ww5bbbnn5", "5bbbbn5aa5bbnnn5", "5bbnnn5555bnnnn5",
  "555555....555555"
};

static const char *const CIRCUIT[] = {
  "......555555555555", ".....5aannnnnnnnnn", "....5aabbbbbbbnnnn",
  "...5waabb555555555", "..5waabb5wwwwwwwww", ".5waabn5w000000000",
  ".5aabn5w0000000000", "5waab5w00000000000", "5aab5w000055000000",
  "5abn5w0005bb500000", "5bbn5w0005ab500001", "5bbn5w000055000011",
  ".5bn5a000000000111", ".5nn5a000000001111", ".5nn5ba0000001111b",
  "..55nbbaaaaaaaabbb", "...5nbbbbbbbbbbnnn", "...55nnnnnnnnnnnnn",
  "....5a555555555555", "....5bananannnnnnn", "....5bnananbbbbbbb",
  ".....5bnnnnnnnnnnn", ".....5555555555555"
};
static const char *const PISTON[] = {
  "...555555555555...", "..5waaaaaaaaabb5..", ".5waabbbbbbbbbbn5.",
  ".5aabbb5555bbbbn5.", ".5abbb5waab5bbnn5.", ".5bbbb5abbn5bnnn5.",
  ".5bbnn5bbnn5nnnn5.", ".5bnnnn5555nnnnn5.", ".5555555555555555.",
  ".5wwwwwwwwaaabb5..", ".555555555555555..", ".5wwwwwwwaaabb5...",
  ".55555555555555...", ".5wwwwwwwaaabb5...", ".55555555555555...",
  "..5aaaaaaaabb5....", "..5bbbbbbbbb5.....", "...555555555......"
};
static const char *const COIL[] = {
  ".......5........", "......5g5.......", ".....5gg5.......",
  "....5gag5.......", "....5agg5.......", "...5agg45.......",
  "...5agg45.......", "...5agg45.......", "...5gggg5.......",
  "...5ggggg5..55..", "...5ggggg455y5..", "...5gggggg4yo5..",
  "...5ggggggg45...", "....5ggggggg5...", "....5gggggggg555",
  ".....5ggggggggy5", ".....5ggggggg4o5", "......54gggggg45",
  ".......54gggggg5", "........544gggg5", ".........5544445", "...........55555"
};
static const char *const CAT_TAIL[] = {
  "......55555.....", ".....5ywww05....", "....5ywww005....",
  "....5yyoo005....", "....5ooook5.....", "....5okkkk5.....",
  "...5ykkkk5......", "...5yooo5.......", "..5yoooo5.......",
  ".5yooook5.......", ".5kkkkkk5.......", ".5kkkkk5........",
  "5yooooo5........", "5yooooo5........", "5yoooook5.......",
  ".5kkkkkk5.......", ".5kkkkkko5......", "..5ooooooo555555",
  "...5oooookkooooy", "....55oookkooooo", "......5555kkoooo",
  "..........555555"
};
static const char *const CAPE[] = {
  "........55555...", ".......5ww00w55.", "......5w000w0w05",
  ".....5w0n00w0005", "....5ww0000w0n05", "....500ww000005.",
  "...5w0w00555555.", "...500005ppp5p5.", "...5w005ppp5pp5.",
  "..5w005ppp55pp5.", "..5005ppp55ppp5.", "..505pppp55ppp5.",
  ".5005pppp55ppp5.", ".505pppp555ppp5.", ".505pppp555ppp5.",
  "505pppp5555ppp5.", "505pppp5555ppp5.", "505pppp5555ppp5.",
  "505ppp55555ppp5.", "505ppp55555ppp5.", "505ppp55555ppp5.",
  "505pp555555ppp5.", "505pp555555ppp5.", "505ppp55555ppp5.",
  "5055pp555p55pp5.", "5005ppp55p55pp5.", ".5w055pppp5ppp5.",
  "..5w005ppppppp5.", "...5ww055ppppp5.", "....55500555555.",
  ".......555......"
};

static void trunk(int x, int y) {
  if (g.who == CAT || g.who == LIZARD) {
    int tail = pk_round(3 * pk_sin(g.tick * .16f));
    int cat = g.who == CAT;
    pk_art(cat ? PK_ART(CAT_TAIL) : PK_ART(COIL), x - 31 + tail, y + 13, 0);
  }
  if (g.who == KING) {
    for (int f = 0; f < 2; f++)
      pk_art(PK_ART(CAPE), x + (f ? 13 : -29), y + 4, f);
  }
  for (int s = -1; s <= 1; s += 2) {
    int f = s == RIGHT;
    int step = (g.tick / (g.who == CAT ? 6 : 12)) % 2 == f;
    int dy = step ? (g.who == CAT ? 5 : 1) : 0;
    int foot = MID + s * 15 + (x - MID) / 2 + (g.who == CAT && step ? -s * 3 : 0);
    shadow(foot, 86 + f - dy / 2, 12);
    gear(PK_ART(BOOT), foot - (f ? 10 : 6), 72 + f - dy, f, 0);
  }
  for (int f = 0; f < 2; f++) {
    PkArt top = g.who == BAKER ? PK_ART(SHIRT) :
                g.who == ROBOT ? PK_ART(CIRCUIT) : PK_ART(SINGLET);
    gear(top, x - (f ? 0 : 18), y + 1, f, 0);
    gear(PK_ART(TRUNKS), x - (f ? 0 : 18), 63 + (y - 41) / 2, f, 0);
  }
  if (g.who == ROBOT || g.who == KING) {
    pk_art(PK_ART(GEM), x - 5, y + 10, 0);
    if (g.tick / 6 % 5 == 1) glint(x - 2, y + 13, 2, CREAM);
  }
  if (g.who == CAT) pk_art(PK_ART(BOW), x - 8, y + 6, 0);
}


static const char *const STAR[] = {
  "....5....", "...5w5...", "...5y5...", "555wy5555", "5wyyyyyo5",
  ".5yyyyo5.", "..5yyo5..", ".5yy5oo5.", ".555.555."
};
static const char *const ARROW[] = {
  "........55......",
  "........5w5.....",
  "........5ww5....",
  "555555555wyw5...",
  "5wwwwwwwwwyyw5..",
  "5yyyyyyyyyyyyw5.",
  "5yyyyyyyyyyyyyo5",
  "5ooooooooooooy5.",
  "555555555oooo5..",
  "........5ooo5...",
  "........5oo5....",
  "........5o5.....",
  "........55......"
};
static const char *const DIP[] = {
  "...5555555...", "...5wyyyo5...", "...5wyyyo5...", "...5wyyyo5...",
  "...5wyyyo5...", "...5wyyyo5...", "...5wyyyo5...", "5555wyyyo5555",
  "5wwwyyyyyyyo5", ".5wyyyyyyyo5.", "..5wyyyyyo5..", "...5wyyyo5...",
  "....5wyo5....", ".....5o5.....", "......5......"
};
static const char *const SPARK[] = {
  "...o...........o...", "....yo...w...oy....", "....yyo..w..oyy....",
  "o....yww.y.wwy....o", ".oy..ywwwwwwwy..yo.", "..oyywwwwwwwwwyyo..",
  "...oywwwwwwwwwyo...", "....oywwwwwwwyo....", "...oywwwwwwwwwyo...",
  "ooyywwwwwwwwwwwyyoo", "....oywwwwwwwyo....", "...oywwwwwwwwwyo...",
  "..oyyooywwwyooyyo..", ".oy....oywyo....yo.", ".......oy.yo.......",
  "......oy...yo......", "......o.....o......"
};

static void dazed(int x, int y) {
  for (int i = 0; i < 3; i++) {
    float t = g.tick * .13f + i * 2.0944f;
    int u = x + pk_round(22 * pk_cos(t));
    int v = y + 6 + pk_round(5 * pk_sin(t));
    pk_art_mid(PK_ART(STAR), u, larger(v, 16), g.tick / 6 % 2);
    glint(u + pk_round(4 * pk_sin(t)), v + 6, 1, CREAM);
  }
}

static int swinging(void) {
  return g.phase == SWING || (g.phase == COUNT && !g.hearts && g.age < 8);
}

static void arm(int x, int y, int side, int front) {
  int f = side == RIGHT, lead = side == g.hand;
  int windup = g.phase == WIND && lead;
  int flying = swinging() && lead;
  int open = g.phase == OPEN || (g.phase == COUNT && !g.hp);
  int lift = windup ? smaller(6, g.age) : 0;
  int sx = x + side * (19 + lift / 2);
  int sy = y + 8 - lift;
  int gx = x + side * (19 + lift * 2);
  int gy = y - 6 + side * (g.tick / 9 % 3 - 1) - lift;
  if (open) { gx = x + side * 27; gy = y + 15 + (g.tick / 5 & 1); }
  if (g.phase == COUNT && !g.hearts && g.age >= 8) {
    int cheer = smaller(8, g.age - 8);
    gx += side * cheer;
    gy -= cheer * 2;
  }
  if (windup && g.sweep) { gx += side * 6; gy += 9; }
  if (windup && !g.fake && g.length - g.age <= 4) {
    int t = 5 - (g.length - g.age);
    gx -= side * t * (g.sweep ? 5 : 6);
    gy += t * 8;
  }
  if (flying) {
    gx = MID + side * (g.sweep ? 14 - 5 * g.age : 3 - g.age);
    gy = g.sweep ? 67 : 79;
  }
  if (!front) {
    PkArt shoulder = g.who == BAKER ? PK_ART(SHOULDER) :
                     g.who == ROBOT ? PK_ART(PISTON) : PK_ART(ARMOR);
    gear(shoulder, sx - 9, sy - 7, f, 0);
    // The forearm bridges the drawn shoulder and the moving cuff.
    int ex = sx + side * 4, ey = sy + 7;
    int wx = gx, wy = gy + (flying ? 3 : 16);
    int span = larger(larger(wx - ex, ex - wx), larger(wy - ey, ey - wy));
    if (!span) span = 1;
    for (int layer = 0; layer < 3; layer++) {
      int color = layer == 0 ? INK : kit[g.who][5 - layer];
      for (int i = 0; i <= span; i += 2) {
        int u = ex + (wx - ex) * i / span, v = ey + (wy - ey) * i / span;
        pk_disc(u - (layer == 2), v - (layer == 2), 5 - layer, color);
      }
    }
  } else if (flying) {
    for (int i = 0; i < 3; i++) {
      int h = gy + i * 4;
      pk_line(gx + side * (20 + i * 4), g.sweep ? h : h - 15, gx, h + 2, CREAM);
    }
    gear(PK_ART(STRAIGHT), gx - 13, gy - 3, f, 1);
  } else {
    if (windup) {
      int glow = (g.age / 5) % 2 ? CREAM : GOLD;
      for (int d = -1; d <= 1; d += 2) {
        pk_art(PK_ART(GLOVE), gx - 10 + d, gy, PK_FLASH(glow));
        pk_art(PK_ART(GLOVE), gx - 10, gy + d, PK_FLASH(glow));
      }
      for (int i = -1; i <= 1; i++) {
        int x0 = gx + side * 13, y0 = gy + 7 + i * 6;
        pk_line(x0, y0, x0 + side * (5 + g.age % 4), y0 + i * 4, glow);
        pk_line(x0, y0 + 1, x0 + side * (5 + g.age % 4), y0 + 1 + i * 4, RED);
      }
    }
    gear(f ? PK_ART(RIGHT_GLOVE) : PK_ART(GLOVE), gx - 10, gy, 0, windup);
  }
}

static void rival(void) {
  int swayX = sway(), bob = g.tick / (g.who == CAT ? 4 : 8) % 4;
  int x = MID + swayX;
  int y = 39 + (bob < 2 ? bob : 3 - bob);
  int lean = g.phase == WIND ? g.hand * 3 : 0;
  int flinch = smaller(g.smack, 2);
  x -= g.fist * flinch;
  y += (g.phase == WIND ? 2 : 0) + (g.phase == OPEN ? 1 : 0);
  if (swinging()) { lean = -g.hand * 4; y += 5; }
  if (g.phase == COUNT && !g.hp) {
    x -= g.fist * smaller(g.age, 7);
    y += (g.age * (g.age - 8)) / 7;
  }
  trunk(x, y);
  for (int side = -1; side <= 1; side += 2) arm(x, y, side, 0);
  int hx = x + lean - g.fist * flinch, hy = y - 25 + (bob == 3);
  if (g.smack) hy += g.fist == RIGHT ? -3 : 3;
  if (g.phase == OPEN && !g.smack) hx += pk_round(pk_sin(g.tick * .24f) * 3);
  face(hx, hy);
  for (int side = -1; side <= 1; side += 2) arm(x, y, side, 1);
  if (g.phase == OPEN) dazed(hx, hy);
}

static const char *const FLOORED[] = {
  ".............55555.",
  "............5awww05",
  "...........5aabbw05",
  "...........5abbbw05",
  "..........5abbbbw05",
  "...55555555abbwnw05",
  "555ss5w005abbbwnw05",
  "5ssss5w005abbbbnw05",
  "5sssk5w005abbwnnw05",
  "5kkkk50015abbwnnw05",
  "5555555555bbnnnn005",
  ".........5nnnnnn105",
  "..........55555555."
};

static void mat_ko(void) {
  int y = 81 - (g.age >= 20 && g.age <= 24 ? 2 : 0);
  shadow(MID, y + 9, 46);
  gear(PK_ART(FLOORED), 109, y - 12, 0, 0);
  gear(PK_ART(FLOORED), 117, y - 5, 0, 0);
  gear(PK_ART(GLOVE), 93, y - 27, 1, 0);
  for (int f = 0; f <= 1; f++) {
    gear(PK_ART(TRUNKS), 106 - (f ? 0 : 18), y - 7, f, 0);
    PkArt top = g.who == BAKER ? PK_ART(SHIRT) :
                g.who == ROBOT ? PK_ART(CIRCUIT) : PK_ART(SINGLET);
    gear(top, 94 - (f ? 0 : 18), y - 15, f, 0);
  }
  pk_art_turn(head(), 71, y - 5, -1.5707963f, 1, 0);
  for (int i = -1; i <= 1; i += 2)
    pk_art(PK_ART(CROSS), 70, y - 8 + 5 * i, PK_FLASH(g.who == ROBOT ? AQUA : INK));
  gear(PK_ART(GLOVE), 79, y - 10, 0, 0);
  dazed(68, y - 30);
}

static void hints(void) {
  if (g.phase == WIND) {
    int bounce = (g.age / 5) % 2;
    if (g.sweep) pk_art(PK_ART(DIP), MID - 6, 57 + bounce * 2, 0);
    else pk_art(PK_ART(ARROW), MID - 8 - g.hand * (42 + bounce * 2), 62, g.hand > 0);
  }
  if (g.phase == OPEN) {
    int a = 29 + 2 * (g.punch && g.fist == RIGHT);
    int b = 46 + 2 * (g.punch && g.fist == LEFT);
    pk_key_big(130, a, PK_A, 0);
    pk_key_big(130, b, PK_B, 0);
  }
  if (g.smack > 4 || g.hurt > 20) {
    int x = g.smack ? g.aimX - g.fist * 4 : MID;
    int y = g.smack ? g.aimY - 4 : 88;
    pk_art_mid(PK_ART(SPARK), x, y, g.smack % 2);
  }
}

static const char *const WATCH[] = {
  "...555...", "..55y55..", ".5wwwww5.", "5wwww5ww5", "5www5www5",
  "5www55ww5", "5wwwwwww5", ".5ooooo5.", "..55555.."
};
static const char *const SHIELD[] = {
  "...555...", "555waa555", "5waaaaab5", "5waa5aab5", "5aa555ab5",
  ".5aa5ab5.", ".5aaabb5.", "..5abb5..", "...555..."
};

static void numbers(void) {
  for (int i = 0; i < 6; i++) {
    if (!g.pop[i].life) continue;
    int x = g.pop[i].x, y = g.pop[i].y - (28 - g.pop[i].life);
    int n = g.pop[i].n, c = g.pop[i].color;
    int w = n < 0 ? 11 : n < 100 ? 17 : 23;
    if (n >= 100) pk_art(c == GOLD ? PK_ART(WATCH) : PK_ART(SHIELD), x - 23, y - 1, 0);
    for (int j = 0; j < g.pop[i].stars; j++)
      pk_art_mid(PK_ART(STAR), x + 10 * j - 5 * (g.pop[i].stars - 1), y + 13, 0);
    // The quickest jab is nine steps apart. Each score rises nine pixels
    // before another one can appear in the same place.
    for (int j = -1; j <= 1; j++)
      for (int k = -1; k <= 1; k++) {
        if (!j && !k) continue;
        pk_sign(x - w / 2 + k, y + j, n < 0 ? '-' : '+', INK);
        pk_num(x - w / 2 + k + 6, y + j, n < 0 ? -n : n, INK);
      }
    pk_sign(x - w / 2, y, n < 0 ? '-' : '+', c);
    pk_num(x - w / 2 + 6, y, n < 0 ? -n : n, c);
  }
  if (g.phase == COUNT && g.age >= 23 && pk_phase() != PK_RESULT) {
    int n = smaller(10, 1 + (g.age - 23) / 9);
    int y = 23 + smaller(2, (g.age - 23) % 9);
    int x = g.hearts ? MID : 148;
    for (int i = -1; i <= 1; i++) {
      pk_num_big(x + i, y - 1, n, INK, 3);
      pk_num_big(x + i, y + 2, n, INK, 3);
    }
    pk_num_big(x, y, n, GOLD, 3);
    if (n == 10 && g.hearts) {
      pk_art(PK_ART(STAR), x - 31, y + 6, 0);
      pk_art(PK_ART(STAR), x + 22, y + 6, 0);
    }
  }
}

static const char *const CUP[] = {
  ".5555555.", "55wyyyo55", "55yyoyo55", ".5yoyyo5.",
  "..5ooo5..", "...5y5...", "..55o55..", "..55555.."
};
static void hud(void) {
  pk_hud(g.hearts, HEARTS, -1);
  pk_art(PK_ART(CUP), 46, 1, 0);
  pk_num(57, 2, g.round + 1, INK);
  int hp = stamina[g.who], w = g.hp * 62 / hp;
  pk_box(74, 2, 66, 7, INK);
  pk_box(76, 4, 62, 3, LCD3);
  pk_box(76, 4, w, 3, g.hp <= 3 ? RED : GOLD);
  pk_box(76, 4, w, 1, CREAM);
  for (int i = 1; i < hp; i++) pk_box(76 + i * 62 / hp - 1, 4, 1, 3, INK);
}

static void draw(void) {
  stadium();
  if (g.phase == COUNT && !g.hp && g.age >= 18) mat_ko();
  else rival();
  boxer();
  hints();
  pk_bits_draw(0, 0);
  numbers();
  hud();
}

const PkGame pk_tiny_punch = {
  "tiny-punch", "TINY PUNCH", "Dodge with arrows, then punch with {A} or {B}.", PK_GAMEPAD,
  .start = start, .step = step, .draw = draw, .bot = bot
};
