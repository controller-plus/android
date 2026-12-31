// HOME RUN. The shadow reaches the front of the plate on the sweet beat.
#include "../pocket.h"

enum { PITCH, FLIGHT, LANDED, MISSED };
enum { STRAIGHT, LOB, FAST, CURVE };
enum { GRASS, POND, WINDOW, TRUCK };
enum { BALLS = 10, WALL = 100, PAN = 92, WINDUP = 90, RECOVER = 33 };
enum { PERFECT = 3, HIT = 9, BUFFER = 6 };

static struct Game {
  int phase, age, number, kind, gold, travel, bend, light;
  int swing, bunt, saved, save_bunt, freeze;
  float power, save_power;
  int dist, metres, streak, crossed, bonus, target, duration, shot;
  int from_x, from_y, to_x, to_y;
} g;

static int mid(void) { return pk.w / 2; }
static int plate(void) { return pk.h - (pk.demo ? 31 : 18); }
static int zone(void) { return plate() - 21; }
static int mound(void) { return pk.h - 67; }
static int timing(void) { return g.age - WINDUP - g.travel; }
static int homer(void) { return g.dist >= WALL; }
static int factor(void) { return g.gold ? 3 : 1; }
static int dusk(void) { return g.light >= 1; }
static int night(void) { return g.light == 2; }
static float ease(float t) {
  t = pk_clamp(t, 0, 1);
  return t * t * (3 - 2 * t);
}
static int rest(void) {
  if (g.phase == MISSED) return 37;
  if (!homer()) return 48;
  return 96 + (g.target ? 16 : 0) + (g.streak == BALLS ? 180 : 0);
}
static int rise(int t) { return pk_round(PAN * ease((t - 40) / 68.0f)); }
static int pan(void) {
  if (!homer()) return 0;
  if (g.phase == LANDED) return pk_round(PAN * ease((rest() - g.age) / 48.0f));
  return rise(g.age);
}

static void next_ball(void) {
  g.number++;
  g.light = (pk.frame >= 20 * PK_FPS) + (pk.frame >= 45 * PK_FPS);
  g.phase = PITCH;
  g.age = g.dist = g.metres = g.crossed = g.bonus = g.target = g.shot = 0;
  g.swing = -1;
  g.bunt = g.saved = 0;
  g.gold = g.number % 5 == 0;
  g.kind = STRAIGHT;
  if (g.number == 3) g.kind = LOB;
  if (g.number == 4) g.kind = FAST;
  if (g.number == 6) g.kind = CURVE;
  if (g.number > 6) g.kind = pk_range(LOB, CURVE);
  g.bend = pk_chance(0.5f) ? -1 : 1;
  g.travel = 72 - g.number * 2;
  if (g.kind == LOB) g.travel += 19;
  if (g.kind == FAST) g.travel -= 13;
  if (g.kind == CURVE) g.travel += 4;
  if (g.number > 4) g.travel += pk_range(-4, 5);
}
static void start(void) {
  g = (struct Game){0};
  next_ball();
}

// Project the same pitch for the ball, its shadow and the batter's eye.
static int shadow_y(int dt) {
  float t = 1 + (float)dt / g.travel;
  return mound() + pk_round((plate() - mound()) * t * (0.58f + 0.42f * t));
}
static void incoming(int dt, int *x, int *y) {
  // Spend the break early. All four throws finish on the same beat over the plate.
  float t = pk_minf(1, 1 + (float)dt / g.travel);
  float arc = t * (1 - t) * (1 - t);
  float bend = g.kind == CURVE ? 160 * g.bend : 0;
  float lift = g.kind == LOB ? 201 : g.kind == FAST ? 12 : 44;
  *x = mid() + pk_round(-8 * (1 - t) + bend * arc);
  *y = zone() + (dt > 0 ? dt : pk_round((t - 1) * (zone() - mound() + 19) - lift * arc));
}
static int truck(int frame) { return (frame / 3 + 32) % (pk.w + 44) - 22; }

static void contact(int dt) {
  int error = dt < 0 ? -dt : dt;
  int perfect = error <= PERFECT && !g.bunt;
  incoming(dt, &g.from_x, &g.from_y);
  if (g.bunt) g.dist = 24 - error;
  else if (perfect) g.dist = 96 + pk_round(55 * g.power) - 6 * error;
  else g.dist = 84 - (error - 4) * 12 + pk_round((g.power - 0.7f) * 24);
  g.phase = FLIGHT;
  g.age = g.saved = g.swing = 0;
  g.freeze = perfect ? 4 : 2;
  g.duration = 46 + g.dist;
  g.shot = dt;
  if (homer()) {
    g.to_x = mid() + 15 * dt;
    g.to_y = 94 - (g.dist - WALL) * (dt >= 2 ? 3 : 2) / 5;
    // Predict the moving target at touchdown, including the frozen steps.
    int cab = truck(pk.frame + 1 + g.freeze + g.duration);
    if (pk_absf(g.to_x - 37) <= 35 && pk_absf(g.to_y - 78) <= 14) {
      g.target = POND;
      g.to_y = 79;
    } else if (pk_absf(g.to_x - 118) <= 13 && pk_absf(g.to_y - 63) <= 16) {
      g.target = WINDOW;
      g.to_x = 118;
      g.to_y = 63;
    } else if (pk_absf(g.to_x - cab) <= 17 && pk_absf(g.to_y - 87) <= 15) {
      g.target = TRUCK;
      g.to_x = cab;
      g.to_y = 84;
    }
  } else {
    float spread = g.dist < 30 ? g.dist / 30.0f : 1;
    g.to_x = mid() + pk_round(pk_clamp(dt * 10.0f, -68, 68) * spread);
    g.to_y = plate() - 4 - g.dist * 2 / 3;
  }
  pk_burst(g.from_x, g.from_y, perfect ? 22 : 8, perfect ? 2.2f : 1.1f, GOLD, CREAM);
  pk_puff(mid() - 44, plate() + 5, 6, LCD0);
  pk_sound(g.bunt ? S_BOUNCE : S_HIT);
  if (perfect) pk_sound(S_BOOM);
  pk_buzz(perfect ? PK_HEAVY : g.bunt ? PK_LIGHT : PK_MEDIUM);
}

static void pitch(const PkPad *in) {
  int dt = timing();
  if (g.age == 15 && g.gold) pk_sound(S_GEM);
  if (g.age == 30 || g.age == 60) pk_sound(S_TICK);
  if (g.age == WINDUP) {
    pk_sound(S_WHOOSH);
    pk_puff(mid() + 3, mound(), 4, LCD0);
  }
  if (in->swing > 0 || (in->pressed & (PK_A | PK_B))) {
    g.saved = BUFFER + 1;
    g.save_bunt = in->swing <= 0 && !(in->pressed & PK_A);
    g.save_power = in->swing > 0 ? pk_clamp(in->swing, 0.4f, 1.4f) : 1.0f;
  }
  if (g.saved && g.swing < 0 && dt <= HIT + BUFFER) {
    g.power = g.save_power;
    g.bunt = g.save_bunt;
    g.saved = 0;
    g.swing = 0;
    if (dt >= -HIT && dt <= HIT) {
      contact(dt);
      return;
    }
    // A foul tip still reaches the mitt. Pay a few points for a close call.
    if (dt >= -HIT - BUFFER) g.bonus = (HIT + BUFFER + 1 - (dt < 0 ? -dt : dt)) * factor();
    pk_sound(S_WHOOSH);
  }
  if (g.saved) g.saved--;
  if (dt > HIT + BUFFER) {
    g.phase = MISSED;
    g.age = g.streak = 0;
    g.swing = -1;
    g.freeze = 2;
    pk_add(g.bonus);
    pk_sound(S_HIT);
    pk_buzz(PK_LIGHT);
    pk_puff(mid() + 6, plate() - 8, 7, LCD0);
  }
}

static void flight(void) {
  int metres = g.age * g.dist / g.duration;
  pk_add((metres - g.metres) * factor());
  g.metres = metres;
  if (g.age == 6 && homer()) pk_sound(S_POWER);
  if (g.metres >= WALL && !g.crossed) {
    g.crossed = g.age;
    g.streak++;
    pk_sound(S_WIN);
    pk_buzz(PK_MEDIUM);
    pk_burst(14, 53, 14, 1.5f, GOLD, CREAM);
    pk_burst(pk.w - 14, 53, 14, 1.5f, GOLD, CREAM);
  }
  if (g.age < g.duration) return;
  if (!homer()) g.streak = 0;
  g.phase = LANDED;
  g.age = 0;
  if (g.target) {
    g.bonus = (g.target == POND ? 30 : g.target == WINDOW ? 50 : 80) * factor();
    pk_add(g.bonus);
    pk_sound(g.target == POND ? S_SPLASH : S_GEM);
    pk_buzz(PK_HEAVY);
    pk_burst(g.to_x, g.to_y, 24, 1.6f, CREAM, g.target == POND ? AQUA : GOLD);
  } else {
    pk_sound(S_BOUNCE);
    pk_buzz(PK_LIGHT);
    pk_puff(g.to_x, g.to_y, 8, LCD0);
  }
}
static int celebrating(void) {
  return g.crossed && (g.streak % 3 == 0 || g.streak == BALLS || pk.frame >= 80 * PK_FPS);
}
static int salute_age(void) {
  return g.age + (g.phase == LANDED ? g.duration : 0) - g.crossed;
}
static void step(const PkPad *in) {
  if (g.freeze) { g.freeze--; return; }
  pk_bits_step();
  g.age++;
  if (g.swing >= 0 && ++g.swing >= RECOVER) g.swing = -1;
  if (celebrating() && salute_age() % 76 == 19) {
    pk_sound(S_BOOM);
    pk_buzz(PK_LIGHT);
  }
  if (g.phase == PITCH) pitch(in);
  else if (g.phase == FLIGHT) flight();
  else {
    if (g.age == 14 && g.bonus) pk_sound(S_COIN);
    if (g.age >= rest()) {
      if (g.number == BALLS) pk_over();
      else next_ball();
    }
  }
}

// Watch the shadow enter the plate. Try both foul lines, sometimes misjudge a break.
static void bot(PkPad *p) {
  static const int lead[BALLS] = { -3, 1, -1, -7, 0, 5, -3, 1, 4, 2 };
  if (g.phase != PITCH || g.age < WINDUP || g.swing >= 0) return;
  int aim = lead[g.number - 1];
  if (g.number > 3) aim += (pk.frame - g.age) % 5 - 2;
  if (shadow_y(timing()) >= plate() + pk_round(aim * (plate() - mound()) / 49.0f)) p->swing = 0.88f + 0.1f * (g.number % 6);
}

// The brim and ear guard stay distinct even when the title covers the jersey.
static const char *const HELMET[] = {
  ".........55555555............",
  "......555aaawwwyy555.........",
  "....55aaabbbbyyyyobn55.......",
  "...5awwabbbbbbbyyoobbn5......",
  "..5awwabbbbbbbbyyyobbbn5.....",
  ".5aaabbbbbbbbbbyyyobbbn5.....",
  ".5aabbbbnnnbbbbbyyobbbbn5....",
  "5abbbbbbbbbbbbbbyyo55555555..",
  "5abbbbbbbbbbbbb5555aaaabbbb5.",
  "5bbbbbbbbbbbb55bbbbbbnnnnnnn5",
  "5bbbbbbbbbbb5nnnn55555555555.",
  "5bbbbbbbbbbbn5555kkks555.....",
  "5nbbbbbbbbbbbnnn5sssss5......",
  "5nbbbbbbbbbabbbn5ss5555......",
  ".5nbbbbbbbabbbbbn5ss5w5......",
  ".5nnnbbbbbbb55bbn5ss555......",
  "..5nnnnnnnbb55bbn5ss5555.....",
  "...555nnnnbbbbbnn5sosss5.....",
  "..5kkk5555nbbbnn5sssss5......",
  ".55k55kk5knnnnn5kss555.......",
  "...5..55k555555kk555.........",
  "........5kkkk5555............",
  ".........5555................"
};
static const char *const BACK[] = {
  ".........55555555.........",
  "......555aaawyybb555......",
  "....55aaabbbyyyobbbn55....",
  "...5awwabbbbyyyobbbbn5....",
  "..5awwabbbbbyyyobbbbbn5...",
  ".5aaabbbbbbbyyyobbbbbbn5..",
  ".5aabbbnnnbbyyyobbnnnbn5..",
  "5abbbbbbbbbbyyyobbbbbbbn5.",
  "5abbbbbbbbbbyyyobbbbbbbn5.",
  "5bbbbbbbbbbbyyyobbbbbbbn5.",
  "5bbbbbbbbbbbyyyobbbbbbbn5.",
  "5bbbbbbbbbbbbyyobbbbbbbn5.",
  "5nbbbbbbbbbbboobbbbbbbnn5.",
  ".5nbbbbbbbbbbbbbbbbbbbn5..",
  ".5nnnbbbbb555555bbbbnnn5..",
  "..5nnnnnn5kk5kkk5nnnnn5...",
  "..5nbnnnn55555555nnnbn5...",
  "...5nn555kkkk5kkk555n5....",
  "..55k5kk55555k555kkk55....",
  "....55kkk55kkkkk55k5......",
  "......55k5k5kk555.5.......",
  "........555555............"
};
static const char *const LOOK[] = {
  ".......55555555555........",
  ".....55aaawwyyybbb55......",
  "....5awwaabbyyyobbbn5.....",
  "...5awwabbbbyyyobbbbn5....",
  "..5aaabbbbbbyyyobbbbbn5...",
  ".5aabbbbbbbbyyyobbbbbbn5..",
  ".5abbbbbb55555555555bbn5..",
  "5abbbb555aaaabbbbbbb555n5.",
  "5bbbb5bbbbbbbnnnnnnnnnn55.",
  "5bbb5nnnnn55555555555555n5",
  "5bbbn55555kkkssskkkk5bbn5.",
  "5bbb5kssssssssssssss5bbn5.",
  "5bbb5ssss55sssss55ss5bbn5.",
  "5nbbn5sss5wsssss5wss5bbn5.",
  "5nbbn5sss55sssss55ss5bbn5.",
  ".5nbn5ssssssoossssss5bn5..",
  ".5nn5ksoosssssssssoo5nn5..",
  "..55k5ssssss555ssss5k55...",
  "..55k55ssss5www5ss55k5....",
  "....55k55sssssss55k55.....",
  ".......5k5555555k55.......",
  ".........5555555.........."
};
static const char *const SHIRT[] = {
  ".....55555555555.....",
  "....5wwrrrrrrddd5....",
  "...5awwwddddddwww5...",
  "..5bawwwwwwwwwwwab5..",
  ".5bb5wwwwwwwwwww5bn5.",
  "5abn5wwwnnnnnnww5abn5",
  "5wwn5wwwnnwwnnww5wwa5",
  ".5555wwwwwwnnwww5555.",
  "....5awwwwnnwwwa5....",
  "....5awwwwnnwwwa5....",
  "....5aawwwnnwwaa5....",
  "...5waawwwwwwaaaa5...",
  "...5a5nnn5ww5nn5a5...",
  "....5555555555555...."
};
static const char *const STANCE[] = {
  "....555555555555555.....",
  "....5awwwwwwwwwwaa5.....",
  "...5awwwwwwaaawwwaa5....",
  "...5wwwwwna55nwwwwa5....",
  "..5awwwwa55..5awwwaa5...",
  "..5aaaaa5.....5aaaaa5...",
  "..5nnnnn5......5nnnnn5..",
  "..5bbbbb5......5bbbbb5..",
  ".55aabbb55.....5aabbb55.",
  "5wbbnnnnbb5....5bbnnnbb5",
  "5nnnwwwwww5....5nnwwwww5",
  ".555555555......5555555."
};
static const char *const STRIDE[] = {
  "......555555555555555.......",
  ".....5awwwwwwwwwwwwaa5......",
  "....5awwwwwaaaawwwwwwa5.....",
  "...5awwwwaa5555aawwwwwa5....",
  "..5aaawaa55....55aawwwaa5...",
  "..5nnaaa5........5aaaaaa5...",
  ".5bbnnn5..........5nnnnn5...",
  "5abbnb55...........5bbbbn5..",
  "5wnnnbb55..........5aabbb55.",
  ".5wwwwwww5.........5bbnnnbb5",
  "..5555555..........5nnwwwww5",
  "....................5555555."
};
static const char *const GRIP[] = {
  "..55555......",
  ".5wwwwa5.....",
  "5wwaaaa5.555.",
  "5wwwwa555bbb5",
  ".5aa5wwww5bn5",
  ".555wwwaa5nn5",
  "...5wwwww555.",
  "....5aaa5....",
  ".....555....."
};
static const char *const BUNT_HAND[] = {
  "..5555.",
  ".5wwww5",
  ".5wwaa5",
  "5wwwww5",
  "5awaaw5",
  ".5aaa5.",
  "..555.."
};
static const char *const ELBOW[] = {
  "...555555...",
  "..5abbbbn5..",
  ".5abbbbn5a5.",
  "5awbbbn5wwa5",
  ".5awbn5aaa5.",
  "..55555555.."
};
static const char *const SCARF[] = {
  ".................5555555.",
  "..5555555......55rrrrrrd5",
  "55rrrrrrr555555rrrrddd55.",
  ".5rrddddrrrrrrrddd5555...",
  "5ddd5555dddddddd55.......",
  "5555....55555555........."
};
static const char *const TAIL[] = {
  "..................555555.",
  "..............5555rrrrrd5",
  "...........555rrrrdddd55.",
  "......55555rrrrddd5555...",
  ".55555rrrrrdddd555.......",
  "..5rrrrdddd5555..........",
  ".5ddddd5555..............",
  "5555555.................."
};
static const char *const BAT[] = {
  "..555..............",
  ".5wwy5.............",
  "5wwwyo5............",
  "5wwyyok5...........",
  ".5wyyok5...........",
  ".5wwyyok5..........",
  "..5wyyok5..........",
  "..5wwyyok5.........",
  "...5wyyok5.........",
  "...5wwyyok5........",
  "....5wyyok5........",
  "....5wwyyok5.......",
  ".....5wyyok5.......",
  ".....5wwyyok5......",
  "......5wyyok5......",
  "......5wwyok5......",
  ".......5wyook5.....",
  "........5wyok5.....",
  "........5wyook5....",
  ".........5wyok5....",
  ".........5wyok5....",
  "..........5yook5...",
  "...........5yok5...",
  "...........5yok5...",
  "............5yo5...",
  "............5yo5...",
  ".............5nk5..",
  ".............5bn5..",
  "..............5nk5.",
  "...............55.."
};
static const char *const BARREL[] = {
  "..................5555555555555555.",
  "..........55555555wwwwwwwwwwwwwwww5",
  "5555555555yyyyyyyyyyyyyyyyyyyyyyyy5",
  "5obnnnnnnoyyyyyyyyyyyyyyyyyyyyyyyo5",
  "5555555555kkkkkkkkoooooooooooooook5",
  "..........55555555kkkkkkkkkkkkkkk5.",
  "..................555555555555555.."
};
static const char *const MITT[] = {
  "....55..55........",
  "..55yo55yo555.....",
  ".5yo5oo5oo5yo5....",
  ".5yo5oo5oo5oo5.55.",
  "5oyo5oo5oo5oo55yo5",
  "5oyo5kk5kk5ok5yo5.",
  "5kookkkkkkkkk5oo5.",
  ".5kokk55555kkoo5..",
  ".5kok5kkkkk5ko5...",
  "..5okkkkkkkko5....",
  "...5oo5555oo5.....",
  "....55yyyy55......",
  ".....555555......."
};

static void shade(int x, int y, int w, int c) {
  pk_box(x - w + 3, y - 1, 2 * w - 5, 3, c);
  pk_box(x - w, y, 2 * w + 1, 1, c);
}

static void batter(int pan_y) {
  int t = g.swing, miss = g.phase == MISSED && g.age > 5;
  int across = t >= 0 && t < 25 && !miss;
  int load = g.phase == PITCH && g.age >= 60 && t < 0;
  int cheer = g.phase == LANDED && homer();
  int jump = cheer ? pk_round(6 * pk_absf(pk_sin(g.age * 0.21f))) : 0;
  int bob = (pk.frame / 24 & 1) - load + (across && t < 5 ? 2 : 0) + miss;
  int x = mid() - 36 + (across ? 3 : 0) - load;
  int foot = plate() + 7 + pan_y, y = foot - 48 - jump;
  if (y > pk.h + 3) return;
  shade(mid() - 34, foot, 18, LCD3);
  shade(mid() - 33, foot, 11, LCD4);
  pk_art(across ? PK_ART(STRIDE) : PK_ART(STANCE), x - (across ? 15 : 12), y + 36, 0);
  pk_art(PK_ART(SHIRT), x - 10, y + 23 + bob, 0);
  y += bob;
  int wave = pk.frame / 10 & 1;
  pk_art(wave ? PK_ART(SCARF) : PK_ART(TAIL), x - 28, y + 20, 0);
  if (across && t >= 10 && !g.bunt) {
    // The bat wraps behind the helmet, ending on the far shoulder.
    pk_art(PK_ART(BARREL), x - 23, y + 15 + (t - 10) / 3, PK_FLIP_X);
  }
  if (miss) {
    pk_art(PK_ART(LOOK), x - 12, y + 2, 0);
    int drip = (g.age - 6) / 3;
    pk_box(x + 13, y + 9 + drip, 3, 4, LCD5);
    pk_box(x + 14, y + 9 + drip, 1, 3, AQUA);
  } else if ((across && !g.bunt && t > 1) || cheer) {
    pk_art(PK_ART(BACK), x - 13, y - 1, 0);
  } else {
    pk_art(PK_ART(HELMET), x - 12, y, 0);
    if (pk.frame % 156 < 5) pk_box(x + 8, y + 14, 2, 3, SKIN);
  }

  if (across && (t < 10 || g.bunt)) {
    int cy = zone() + pan_y + (g.phase == FLIGHT ? g.from_y - zone() : 0);
    int cx = g.phase == FLIGHT ? g.from_x : mid();
    int grip = x + 14, gy = y + (g.bunt ? 21 : 24);
    if (t < 6 && !g.bunt) {
      for (int i = 1; i <= 3; i++) {
        int end = cx + 7 - i * 3 + t;
        pk_line(grip + 4, gy + 3 + i, end - 4, cy + 4 + i * 2, i == 2 ? CREAM : GOLD);
        pk_line(end - 4, cy + 4 + i * 2, end, cy + 1 + i, CREAM);
      }
    }
    float a = pk_atan2(cy - gy, cx - grip);
    if (!g.bunt && t > 2) a = pk_mix(a, -1.83f, (t - 2) / 8.0f);
    pk_art(PK_ART(ELBOW), x + 6, gy - 1, 0);
    pk_art_turn(PK_ART(BARREL), grip + 14 * pk_cos(a), gy + 14 * pk_sin(a), a, 1, 0);
    if (g.bunt) {
      pk_art(PK_ART(BUNT_HAND), grip - 4, gy - 3, 0);
      pk_art(PK_ART(BUNT_HAND), grip + 5, gy - 3 + pk_round(8 * pk_sin(a)), PK_FLIP_X);
    } else pk_art(PK_ART(GRIP), grip - 7, gy - 4, PK_FLIP_X);
  } else if (across || cheer) {
    int lift = cheer ? 6 : 0;
    if (cheer) pk_art(PK_ART(BAT), x + 5, y - 12, PK_FLIP_X);
    pk_art(PK_ART(ELBOW), x + 5, y + 21 - lift / 2, PK_FLIP_X);
    pk_art(PK_ART(GRIP), x + 5, y + 16 - lift, PK_FLIP_X);
  } else {
    int hx = x - 13, hy = y + 20 + (miss ? 8 : 0);
    pk_art(PK_ART(BAT), hx - 15, hy - 27 + wave - load, 0);
    pk_art(PK_ART(ELBOW), x - 15, y + 23, PK_FLIP_X);
    pk_art(PK_ART(GRIP), hx - 5, hy - 2, 0);
  }
}

static const char *const SET[] = {
  ".....55555.....",
  "...55yyooo55...",
  "..5yyooo5oo5...",
  "..5oooo5woo5...",
  ".555555555555..",
  "..5k5ssk5sk5...",
  "..5s5sss5ss5...",
  "...5sssss55....",
  "..55w555w555...",
  ".5ww5yyoo5ww5..",
  ".5oo5ooko5oo5..",
  "..555kook555...",
  "....5w55wa5....",
  "....5555555....",
  "....5ww5wa5....",
  "...5aw55wa5....",
  "...5oo55oo5....",
  "..5kkk55kkk5...",
  "..5555.55555..."
};
static const char *const KICK[] = {
  "......55555.....",
  "....55yyooo55...",
  "...5yyyoo5oo5...",
  "...5oooo5woo5...",
  "..55555555555...",
  "...5k5ssk5sk5...",
  "...5s5sss5ss5...",
  ".55.5ssssss5....",
  "5yo55555555.....",
  "5oo5wwwaa5......",
  ".5k5wwooo555....",
  "..5555ww5wwa5...",
  "....5wa55wa55...",
  "....55555oo5....",
  ".....5w5kk5.....",
  ".....5wa55......",
  ".....5oo5.......",
  ".....5oo5.......",
  "....5kkk5.......",
  "....55555......."
};
static const char *const THROW[] = {
  ".........55555.........",
  ".......55yyooo55.......",
  "......5yyooo5oo5.......",
  "..555.5oooo5woo5.......",
  ".5www555555555555......",
  ".5www55k5ssk5sk5.......",
  "..555.5s5sss5ss5.......",
  "..5s5..5sssss55...555..",
  "..5o555w55555w5555yoo5.",
  "..5owwwwww5wwaawo5ook5.",
  "...55555ww5wa55555kk5..",
  ".......5ww5wa5....55...",
  ".......5555555.........",
  "......5awwawwa5........",
  ".....5aaw555wwa5.......",
  ".....5oo5...5oo5.......",
  "....5kkk5...5oo5.......",
  "....5555....5kkk5......",
  "............55555......"
};
static const char *const FOLLOW[] = {
  ".........55555......",
  ".......55yyooo55....",
  "......5yyooo5oo5....",
  "......5oooo5woo5....",
  ".....555555555555...",
  "......5k5ssk5sk5....",
  "..555.5s5sss5ss5....",
  ".5koo555sssss55.....",
  ".5koaww555555o55....",
  "..55555awooww5yo5...",
  "......5aww5oo5ok5...",
  ".......5aa55s555....",
  "........5oo555......",
  "........5oo5........",
  ".......5kkk5........",
  ".......55555........"
};
static const char *const DUCK_DOWN[] = {
  ".....555555.....",
  "...55yyoooo55...",
  "..5yyyooo5ooo5..",
  "..5yyooo5wooo5..",
  "..5oooooooooo5..",
  ".55555555555555.",
  "5oo5ks5ss5sk5oo5",
  "5ok55ssssss55ko5",
  ".55ww555555ww55.",
  "..5awa5ww5awa5..",
  "...5oo5555oo5...",
  "..5kkk5..5kkk5..",
  "..55555..55555.."
};
static const char *const FIELDER[] = {
  "...4444....",
  "..411124...",
  ".44444444..",
  "..404144...",
  "..411114...",
  ".44344344..",
  "4210001344.",
  ".441014334.",
  "..4444444..",
  "..414414...",
  ".4444.444.."
};
static const char *const RUN[] = {
  ".....4444...",
  "....411114..",
  "....44444444",
  "....4410414.",
  "..44.411114.",
  ".412411444..",
  "..441014344.",
  "4421444444..",
  ".444..414...",
  "......4444.."
};

static void pitcher(int y) {
  int x = mid(), t = g.phase == PITCH ? g.age : -1;
  int follow = t >= WINDUP && t < WINDUP + 23;
  shade(x + 1, y, 9, LCD3);
  if (t >= 30 && t < 60) {
    pk_art(PK_ART(KICK), x - 7, y - 20, g.kind == CURVE && g.bend > 0 ? PK_FLIP_X : 0);
  } else if (t >= 60 && t < WINDUP) {
    int lift = t >= 82 ? 2 : 0;
    pk_art(PK_ART(THROW), x - 11, y - 19 + lift, 0);
    if (g.gold) {
      pk_box(x - 9, y - 15 + lift, 3, 2, GOLD);
      pk_box(x - 9, y - 15 + lift, 1, 1, CREAM);
    }
  } else if (g.phase == FLIGHT && !g.bunt && g.age >= 6 && g.age < 36) {
    pk_art(PK_ART(DUCK_DOWN), x - 8, y - 13, 0);
  } else if (follow) {
    pk_art(PK_ART(FOLLOW), x - 9, y - 16, 0);
  } else {
    int bob = (pk.frame / 18) & 1;
    pk_art(PK_ART(SET), x - 7, y - 19 + bob, 0);
    if (pk.frame % 126 < 5) pk_box(x - 3, y - 13 + bob, 5, 1, SKIN);
  }
}
static void fielders(int pan_y) {
  for (int i = 0; i < 4; i++) {
    int right = i & 1;
    int x = mid() + (right ? 1 : -1) * (i < 2 ? 42 : 73);
    int y = mound() + (i < 2 ? -10 : 4);
    int chase = g.phase == FLIGHT || g.phase == LANDED;
    int t = g.phase == LANDED ? g.duration + g.age : g.age;
    int run = chase && t > 6;
    if (run) {
      float progress = ease((t - 6) / 100.0f);
      int sign = g.to_x < x ? -1 : 1;
      int near = (g.to_x > mid()) == right;
      int reach = near ? (i < 2 ? 26 : 31) : 17;
      x += sign * pk_round(progress * pk_minf(reach, pk_absf(x - g.to_x)));
      y += pk_round(progress * pk_clamp((homer() ? 64 : g.to_y) - y, -17, 18));
      right = sign < 0;
      run = t < 106;
    }
    y += pan_y;
    int up = run ? (t / 5 & 1) : ((i + pk.frame / 25) & 1);
    shade(x, y, 5, LCD3);
    pk_art(run && up ? PK_ART(RUN) : PK_ART(FIELDER), x - 5, y - 11 + up, right ? PK_FLIP_X : 0);
  }
}

static const char *const FANS[] = {
  ".....33......33........3",
  ".33.3003....3113..33..30",
  "31133113.33.3003.3003.31",
  "300343343003433433113343",
  "433422343113412342333422",
  "222334444334344433223433",
  "3344.33.32233.33..334443",
  "003.31134333430033113.30",
  "113.30034310331133003.31",
  "334343343113443342334343",
  "122342243334322342122334",
  "344433444123344443443444"
};
static const char *const LIGHTS[] = {
  ".444444444444444.",
  "42004004004004004",
  "42004004004004004",
  "43333333333333334",
  "42004004004004004",
  "42004004004004004",
  ".444444444444444.",
  "...434.....434...",
  "....434...434....",
  ".....4444444....."
};
static const char *const PENNANT[] = {
  "5555.........",
  "4yy55555.....",
  "4oyyyyyy5555.",
  "4oooyyy555...",
  "4yy5555......",
  "455..........",
  "4............"
};
static const char *const STAR[] = {
  "....5....",
  "...5y5...",
  "...5w5...",
  "555wy5555",
  ".5yyyoo5.",
  "..5yyo5..",
  "..5oyo5..",
  ".5o555o5.",
  ".55...55."
};

static const char *const METRE[] = {
  "ww.w.",
  "w.w.w",
  "w.w.w",
  "w.w.w"
};
static void distance(int x, int y) {
  int end = x + (g.gold ? -2 : 4);
  if (g.metres < 10) end -= 5;
  else if (g.metres < 100) end -= 2;
  pk_num_right(end, y, g.metres, g.gold || g.crossed ? GOLD : CREAM);
  pk_art(PK_ART(METRE), end + 2, y + 3, 0);
  if (g.gold) {
    pk_sign(x + 8, y, 'x', GOLD);
    pk_num(x + 14, y, 3, GOLD);
  }
}

static const char *const COMET[] = {
  "..............www..",
  "..33333333...wwwww.",
  ".....000000.wwwwwa0",
  "33333333333.wwwwwa0",
  ".....000000.wwwwaa0",
  "..33333333...wwaa0.",
  "..............000.."
};
static const char *const LOB_SIGN[] = {
  "......00000........",
  "....00.....00......",
  "...0.........0.....",
  "..0...........0....",
  ".0...........www...",
  "0...........wwwww..",
  "............wwwwa..",
  "............wwwaa..",
  ".............aaa..."
};
static const char *const HOOK[] = {
  ".........00000.....",
  "........0.....0....",
  ".......0.......0...",
  ".......0........0..",
  "..www..0........0..",
  ".wwwww.0........0..",
  ".wwwwa.0.........0.",
  ".wwwaa0..........0.",
  "..aaa............0."
};

static void scoreboard(int y) {
  int x = mid();
  pk_box(x - 19, y + 9, 38, 11, LCD4);
  pk_box(x - 24, y, 48, 15, LCD5);
  pk_box(x - 22, y - 2, 44, 18, LCD5);
  pk_box(x - 22, y - 1, 44, 1, LCD0);
  pk_frame(x - 23, y + 1, 46, 13, LCD3);
  for (int i = -1; i <= 1; i += 2) {
    int post = x + i * 20;
    pk_box(post, y - 10, 1, 10, LCD4);
    pk_art(PK_ART(PENNANT), post, y - 11 + (pk.frame / 12 & 1), 0);
    for (int j = 0; j < 3; j++) {
      int lit = g.phase == PITCH ? g.age >= (j + 1) * 30 : g.streak > j;
      if (g.phase == PITCH || (!g.gold && j < 2))
        pk_box(x + (19 - j * 3) * i - 1, y + 6, 2, 2, lit ? GOLD : LCD3);
    }
  }
  if (g.phase == PITCH && g.gold && g.age < 60) {
    pk_disc(x - 7, y + 7, 3, GOLD);
    pk_dot(x - 8, y + 6, CREAM);
    pk_sign(x - 1, y + 4, 'x', CREAM);
    pk_num(x + 5, y + 4, 3, GOLD);
  } else if (g.phase == PITCH) {
    if (g.kind == LOB) pk_art(PK_ART(LOB_SIGN), x - 9, y + 3, 0);
    else if (g.kind == CURVE) pk_art(PK_ART(HOOK), x - 9, y + 3, g.bend < 0 ? PK_FLIP_X : 0);
    else {
      pk_art(PK_ART(COMET), x - 9, y + 4, 0);
      if (g.kind == FAST) {
        pk_box(x - 9, y + 5, 9, 1, GOLD);
        pk_box(x - 10, y + 7, 11, 1, CREAM);
        pk_box(x - 9, y + 9, 9, 1, GOLD);
      }
    }
  } else if (g.phase == MISSED) pk_sign(x - 2, y + 4, 'x', LCD0);
  else distance(x, y + 4);
}

static void stands(int pan_y) {
  int top = mound() - 40 + pan_y;
  for (int i = 0; i < 2; i++) {
    int x = i ? pk.w - 13 : 13;
    pk_box(x - 1, top - 15, 3, 16, LCD4);
    pk_box(x, top - 15, 1, 16, LCD1);
    pk_art(PK_ART(LIGHTS), x - 8, top - 23, 0);
    if (dusk()) {
      for (int j = 0; j < 5; j++) {
        pk_box(x - 6 + j * 3, top - 22, 2, 2, CREAM);
        pk_box(x - 6 + j * 3, top - 19, 2, 2, night() ? GOLD : CREAM);
      }
    }
  }
  int cheer = g.phase == FLIGHT || (g.phase == LANDED && g.age < 40);
  for (int i = -1; i <= 6; i++) {
    int x = 24 * i + 8;
    int y = top - (int)pk_absf(i - 2.5f) * 3;
    int wave = (pk.frame / (cheer ? 6 : 17) + i + 1) % 6;
    pk_box(x, y - 2, 24, 21, LCD3);
    pk_box(x, y - 2, 24, 1, LCD4);
    pk_box(x, y - 1, 24, 1, LCD0);
    pk_art(PK_ART(FANS), x, y - (wave == 0 ? 2 : wave == 1 || cheer), i & 1);
    for (int j = 0; j < 2; j++) {
      int a = x + j * 12;
      pk_box(a, y + 10, 12, 9, LCD4);
      pk_box(a + 1, y + 12, 11, 6, LCD3);
      pk_box(a, y + 10, 12, 1, LCD0);
      pk_box(a + 1, y + 13, 10, 1, LCD4);
    }
  }
  scoreboard(top - 13);
}

static const char *const BASE[] = {
  "...55555...",
  ".55wwwww55.",
  "5wwwwwwwww5",
  ".550000055.",
  "...55555..."
};
static const char *const PLATE[] = {
  ".5555555555555555555.",
  "5wwwwwwwwwwwwwwwwwww5",
  "5wwwwwwwwwwwwwwwwwww5",
  "5wwwwwwwwwwwwwwwwwww5",
  "5wwwwwwwwwwwwwwwwwww5",
  "5wwwwwwwwwwwwwwwwwww5",
  ".550wwwwwwwwwwwww055.",
  "...5500wwwwwww0055...",
  ".....55000000055.....",
  ".......5500055.......",
  ".........555........."
};

static const char *const HILL[] = {
  "............22222222222222222............",
  "........2222000000000000000002222........",
  ".....2220000111111111111111110000222.....",
  "...22001111111111111111111111111100022...",
  ".22001111221100000000000000011211111112..",
  "2011111111111333333333333333111122111112.",
  "21111221111111111111111111111111111111112",
  ".221111111112211111111111111221111111122.",
  "...22221111111111111111221111111111222...",
  "......32222211111111111111111222223......",
  "...........3333333333333333333..........."
};
static const char *const SPIKES[] = {
  "..3....3...",
  "3.33..3..3.",
  ".33333333.."
};
static const char *const SCUFF[] = {
  ".....22.....",
  "..2.....222.",
  ".......22...",
  "2222........"
};

static void field(int pan_y) {
  int x = mid(), y = plate() + pan_y, my = mound() + pan_y;
  // Alternate bands of cut grass get wider towards the plate.
  pk_box(0, my - 31, pk.w, pk.h, LCD2);
  for (int j = 0; j < 3; j++) {
    int h = 3 + j * 2, top = my - 26 + j * (j * 2 + 6);
    pk_box(0, top, pk.w, h, LCD3);
  }
  for (int i = -1; i <= 1; i += 2) {
    int sx = x + 74 * i;
    for (int j = -3; j <= 4; j++)
      pk_line(x, my - 11 + j, sx, my + 15 + j, j == 4 ? LCD3 : LCD1);
    for (int j = -5; j <= 7; j++)
      pk_line(x, y + j, sx + i * 10, my + 11 + j, j == 7 ? LCD3 : LCD1);
    pk_art(PK_ART(SPIKES), x + i * 54 - 5, my + 4, i > 0);
    pk_art(PK_ART(SPIKES), x + i * 72 - 5, y - 13, i > 0);
    pk_art(PK_ART(SPIKES), x + i * 61 - 5, y + 12, i < 0);
  }
  pk_art(PK_ART(HILL), x - 20, my - 5, 0);

  for (int j = -19; j <= 19; j++) {
    int r = pk_round(65 * pk_sqrt(1.0f - j * j / 374.0f));
    pk_box(x - r - 2, y + j, 2 * r + 5, 1, LCD3);
    pk_box(x - r, y + j, 2 * r + 1, 1, LCD1);
  }
  pk_box(x - 12, y - 20, 25, 1, LCD3);
  pk_box(x - 22, y - 19, 45, 1, LCD1);
  for (int i = -1; i <= 1; i += 2) {
    for (int j = 0; j < 2; j++) {
      pk_line(x + 7 * i, y - 2 + j, x + 82 * i, my + 12 + j, LCD0);
      pk_line(x + (15 + j) * i, y - 6, x + (20 + j) * i, y + 12, LCD0);
      pk_line(x + (41 + j) * i, y - 6, x + (57 + j) * i, y + 12, LCD0);
    }
    pk_line(x + 15 * i, y - 6, x + 42 * i, y - 6, LCD0);
    pk_line(x + 20 * i, y + 12, x + 57 * i, y + 12, LCD0);
    pk_art(PK_ART(SCUFF), x + i * 32 - 6, y + 3, i < 0);
    pk_art(PK_ART(SCUFF), x + i * 47 - 6, y - 11, i > 0);
    pk_art(PK_ART(SCUFF), x + i * 17 - 6, y - 15, i < 0);
    pk_art(PK_ART(BASE), x + 73 * i - 5, my + 12, 0);
  }
  pk_art(PK_ART(PLATE), x - 10, y - 3, 0);
  stands(pan_y);
  fielders(pan_y);
  pitcher(my);
}

static const char *const CLOUD[] = {
  "............00000................",
  "..........000000000..............",
  "........0000000000000............",
  ".....00000000000000000.0000......",
  "....000000000000000000000000.....",
  "..00000000000000000000000000000..",
  "000000000000000000000000000000000"
};
static const char *const TOWER[] = {
  "......3......",
  ".....323.....",
  "...3322233...",
  ".33222222333.",
  "3333333333333",
  ".30112112323.",
  ".30112112323.",
  ".30112112323.",
  ".33333333333.",
  "..3.2...2.3..",
  "..3..2.2..3..",
  "..3...2...3..",
  "..3..2.2..3..",
  "..3.2...2.3..",
  "..3.......3.."
};
static const char *const TREE[] = {
  ".....33333.....",
  "...331111133...",
  "..31101112223..",
  "..31011222223..",
  ".3111221222223.",
  "311122111222223",
  "311221112222323",
  "322222222223233",
  ".3223222233233.",
  "..33332333333..",
  ".....3434......",
  "......43.......",
  "......43.......",
  "......44......."
};
static const char *const DUCK[] = {
  "...555........",
  "..5www5.......",
  "oo5w5w5.....5.",
  ".o5www5...55w5",
  "...5ww5555www5",
  "..5wwww000ww5.",
  "..50www00005..",
  "...55555555..."
};
static const char *const VAN[] = {
  ".55555555555555555.........",
  "5wwwwwwwwwwwwwwwww5........",
  "5wyyyyyyyyyyyyyyyw55555....",
  "5wyooyyyyyyyyyyoyw5yyy55...",
  "5wyoyyyyyyyyyyyyyw5yaaw55..",
  "5wyyyyyyywwyyyyyyw5y5aaaw5.",
  "5wyyyyyywwwwyyyyyw5y5555555",
  "5wyyyyyyywwyyyyyyw5yyyyyyy5",
  "5wyoyyyyyyyyyyyoyw5oyyyyyw5",
  "5wooooo555ooooooow5oo555oo5",
  "5555555nnn55555555555nnn555",
  ".5nnn5n5w5nnnnnnnnnn5n5w55.",
  "..55555nnn55555555555nnn5..",
  ".......555...........555..."
};
static const char *const WINDOW_FRAME[] = {
  "555555555555555",
  "500000000000005",
  ".45wwyy4wyyyo4.",
  ".45wyyy4yyyyo4.",
  ".45yyyy4yyyyo4.",
  ".45yyyy4yyyyo4.",
  ".4555555555554.",
  ".45wyyy4yyyyo4.",
  ".45yyyy4yyyyo4.",
  ".45yyyy4yyyoo4.",
  ".45yyyy4yyooo4.",
  "500000000000005",
  "544444444444445"
};

static void skyline(int pan_y) {
  pk_clear(night() ? LCD4 : dusk() ? LCD2 : LCD1);
  int y = 33 + pan_y / 6;
  if (night()) {
    pk_box(0, y - 7, pk.w, 21, LCD3);
    pk_disc(36, 20, 6, CREAM);
    pk_disc(39, 18, 5, LCD4);
    for (int i = 0; i < 9; i++) {
      int x = i * 15 + 24, h = 13 + i * 11 % 12;
      pk_dot(x, h, LCD0);
      if ((pk.frame / 12 + i) % 9 == 0) pk_box(x, h - 1, 1, 3, CREAM);
    }
  } else {
    int sun_y = 22 + pk.frame / 180;
    pk_disc(pk.w - 37, sun_y, 9, LCD0);
    pk_disc(pk.w - 37, sun_y, 7, dusk() ? GOLD : CREAM);
  }
  for (int i = 0; i < 4; i++) {
    int x = (i * 57 + pk.frame / 13) % (pk.w + 60) - 36;
    int h = (i & 1 ? 20 : 14) + pan_y / 16;
    if (night()) h += 7;
    pk_art(PK_ART(CLOUD), x, h, (i & 1) | (dusk() ? PK_FLASH(night() ? LCD2 : LCD1) : 0));
    pk_box(x - 4, h + 9, 16, 1, dusk() ? LCD2 : LCD0);
  }
  static const int roofs[] = { 5, 9, 1, -6, 3, 0, 7, 4, -1, -5, 3, 7, 2, -4, 4, 6 };
  for (int i = 0; i < 16; i++) {
    int x = i * 10, top = y + roofs[i];
    pk_box(x, top, 11, 30, night() ? LCD3 : LCD2);
    pk_box(x + 7, top, 4, 30, night() ? LCD4 : LCD3);
    pk_box(x + 1, top - 2, 5, 2, night() ? LCD3 : LCD2);
    if (i == 3 || i == 13) pk_box(x + 3, top - 7, 1, 6, LCD3);
    for (int k = 0; k < 4; k++) {
      pk_box(x + 1, top + 2 + k * 4, 2, 2, night() ? ((i + k) % 3 ? LCD2 : CREAM) : LCD1);
      pk_box(x + 4, top + 2 + k * 4, 2, 2, night() ? ((i * 3 + k) % 5 ? LCD2 : LCD0) : LCD1);
    }
  }
  pk_art(PK_ART(TOWER), 43, y - 9, 0);
  if (pan_y == 0) return;
  pk_box(0, 59, pk.w, 64, night() ? LCD2 : LCD1);
  for (int i = 0; i < 11; i++) pk_art(PK_ART(TREE), i * 16 - 5, 49 + (i % 3) * 2, i & 1);
}

static const char *const ROOF[] = {
  "..4444444444",
  ".40000000000",
  ".42223222223",
  "423332233322",
  "422222322222",
  "400000000000",
  "444444444444"
};
static const char *const AWNING[] = {
  "..44444444444444..",
  ".4001222011122204.",
  ".4001222011122204.",
  "400012220111222004",
  "400012220111222004",
  "422234442222444224",
  ".4444...4444...44."
};
static const char *const CAT[] = {
  "5w5.....5w5",
  "5ww55555ww5",
  "5wwwwwwwww5",
  "5ww5www5ww5",
  "5ww5www5ww5",
  "5www555www5",
  ".500050005.",
  "55ww555ww55"
};
static const char *const REEDS[] = {
  ".....4...",
  "....34...",
  "..4.34.3.",
  ".34.33.3.",
  ".33.333..",
  "..333332.",
  "222222222"
};
static const char *const SPRAY[] = {
  "..w............",
  "..w.........w..",
  "...........ww..",
  ".....ww........",
  "......ww.ww...w",
  "ww....ww.ww.ww.",
  ".www..aawwa.ww.",
  "..wwaawwwwaww..",
  "..awwwwaawwa...",
  "...aaawwwaa....",
  ".wwwwwwwwwwww.."
};

static void town(void) {
  int hit = g.phase == LANDED ? g.target : GRASS;
  int age = g.phase == LANDED ? g.age : 0;
  // Rooftop and shutters.
  pk_box(95, 49, 54, 38, LCD4);
  pk_box(96, 51, 45, 34, LCD2);
  pk_box(96, 53, 45, 2, LCD3);
  pk_box(100, 39, 7, 8, LCD3);
  pk_box(99, 38, 9, 2, LCD4);
  pk_box(95, 45, 54, 7, LCD4);
  pk_box(93, 46, 58, 5, LCD2);
  for (int i = 0; i < 5; i++)
    pk_art(PK_ART(ROOF), 92 + i * 12, 45, i > 2 ? PK_FLIP_X : 0);
  pk_box(94, 46, 56, 1, LCD0);
  pk_box(137, 55, 2, 3, LCD3);
  pk_box(96, 71, 5, 2, LCD3);
  pk_box(99, 73, 6, 1, LCD3);
  pk_box(132, 70, 4, 2, LCD3);
  for (int i = 0; i < 3; i++) {
    if (i != 1) {
      int x = 99 + i * 15;
      pk_box(x, 58, 9, 11, LCD4);
      pk_box(x + 1, 59, 6, 8, LCD3);
      pk_box(x + 2, 59, 1, 8, LCD1);
      pk_box(x - 1, 69, 11, 1, LCD0);
    }
    int x = 100 + i * 15;
    pk_box(x - 1, 75, 10, 11, LCD4);
    pk_box(x, 76, 8, 9, LCD3);
    pk_box(x, 76, 7, 1, LCD1);
    pk_box(x + 1, 76, 1, 5, LCD1);
  }
  pk_dot(121, 82, LCD0);
  pk_art(PK_ART(WINDOW_FRAME), 111, 57, 0);
  if (hit == WINDOW) {
    pk_box(113, 59, 11, 9, LCD5);
    int lift = (int)pk_clamp(age - 4, 0, 8);
    pk_art(PK_ART(CAT), 113, 68 - lift, 0);
    if (age == 29 || age == 30) pk_box(115, 63, 7, 1, CREAM);
    pk_box(111, 68, 15, 1, LCD0);
    pk_box(111, 69, 15, 1, LCD4);
    if (lift < 8) pk_box(113, 70, 11, 2, LCD2);
  }
  pk_art(PK_ART(AWNING), 110, 72, 0);
  pk_art(PK_ART(TREE), 83, 71, 0);
  pk_art(PK_ART(TREE), 142, 71, 0);
  // Stepped bank with two little wakes.
  for (int j = -8; j <= 8; j++) {
    int w = 32 - j * j * 2 / 5;
    pk_box(37 - w, 77 + j, w * 2, 1, j < -5 ? LCD3 : j == 8 ? LCD0 : AQUA);
  }
  pk_art(PK_ART(REEDS), 10, 67, 0);
  pk_art(PK_ART(REEDS), 58, 66, PK_FLIP_X);
  pk_art(PK_ART(REEDS), 16, 79, PK_FLIP_X);
  pk_box(25, 71, 21, 1, LCD0);
  pk_box(46, 73, 10, 1, CREAM);
  for (int i = 0; i < 4; i++) pk_box(16 + i * 12 + (pk.frame / 14 + i) % 4, 77 + i % 2 * 5, 6, 1, CREAM);
  for (int i = 0; i < 2; i++) {
    int jump = hit == POND && age < 25 ? pk_round(10 * pk_sin(age * 0.13f)) : 0;
    int x = 23 + 19 * i + pk_round(4 * pk_sin(pk.frame * 0.014f + i));
    pk_box(x - 2, 79 + i * 3, 15, 1, CREAM);
    pk_art(PK_ART(DUCK), x, 71 - jump + i * 3 + (pk.frame / 16 & 1), i);
  }
  if (hit == POND && age < 32) {
    int x = (int)pk_clamp(g.to_x, 21, 51), width = 2 + age / 2;
    pk_box(x - width, 79 - age / 10, 2 * width, 1, CREAM);
    pk_box(x - width + 1, 80 + age / 10, 2 * width - 2, 1, CREAM);
    if (age < 13) pk_art(PK_ART(SPRAY), x - 7, 69 + age / 4, 0);
  }
  pk_art(PK_ART(TREE), 1, 61, 0);
  pk_art(PK_ART(TREE), 69, 62, PK_FLIP_X);

  pk_box(0, 87, pk.w, 18, LCD4);
  pk_box(0, 88, pk.w, 15, LCD3);
  for (int i = 0; i < 8; i++) pk_box(5 + i * 21, 96, 11, 1, LCD1);
  int cab = truck(pk.frame);
  int lift = hit == TRUCK && age < 18 ? pk_round(6 * pk_sin(age * 0.18f)) : 0;
  for (int i = 0; i < 2; i++) {
    int smoke = (pk.frame / 2 + i * 6) % 12;
    pk_box(cab - 16 - smoke, 92 - smoke / 3, 2 + smoke / 6, 1 + smoke / 7, LCD1);
  }
  shade(cab, 94, 14, LCD4);
  pk_art(PK_ART(VAN), cab - 13, 81 - lift + (pk.frame / 9 & 1), 0);
  if (hit == TRUCK && age < 34) {
    for (int i = -1; i <= 1; i++) {
      int hop = age * (34 - age) / (i == 0 ? 14 : 20);
      pk_art(PK_ART(STAR), cab - 8 + i * (age + 4) / 2, 77 - hop, 0);
    }
  }
  pk_box(0, 105, pk.w, 22, LCD2);
  for (int i = 0; i < 10; i++) pk_art(PK_ART(TREE), i * 17 - 2, 101 + i % 2 * 4, i & 1);
}

static const char *const SMALL[] = {
  ".555.",
  "5www5",
  "5www5",
  "5wwa5",
  ".555."
};
static const char *const PIP[] = {
  "..555..",
  ".5www5.",
  "5wwwwb5",
  "5bwwwb5",
  "5bwwwa5",
  ".5waa5.",
  "..555.."
};
static const char *const BIG[] = {
  "...55555...",
  "..5wwwww5..",
  ".5bwwwwbw5.",
  "5wwbwwwbww5",
  "5wwbwwbwww5",
  "5wwwbwbwww5",
  "5wwbwwbwwa5",
  "5wwbwwwbwa5",
  ".5bwwwawa5.",
  "..5awaaa5..",
  "...55555..."
};
static const char *const CLOSE[] = {
  ".....55555.....",
  "...55wwwww55...",
  "..5wwwwwwwbw5..",
  ".5wbwwwwwbwww5.",
  ".5wwbwwwbwaww5.",
  "5wwbwbwwbwwwaw5",
  "5wwwbwwbwwwwww5",
  "5wwwwbwbwwwwwa5",
  "5wwwbwwbwwwwwa5",
  "5wwbwbwwbwwwba5",
  ".5wwbwwwbwwwa5.",
  ".5wbwwwwwbaaa5.",
  "..5awwwaaaba5..",
  "...55aaaaa55...",
  ".....55555....."
};

static void shine(int x, int y, int s, int c) {
  pk_box(x - s, y, s * 2 + 1, 1, c);
  pk_box(x, y - s, 1, s * 2 + 1, c);
  pk_dot(x, y, CREAM);
}

static void ball(int x, int y, int size, int gold) {
  PkArt a = size == 0 ? PK_ART(SMALL) : size == 1 ? PK_ART(PIP) : size == 2 ? PK_ART(BIG) : PK_ART(CLOSE);
  int r = a.h / 2, flip = y >= PK_HUD && (pk.frame / 5 & 1);
  pk_art(a, x - r, y - r, flip);
  if (gold) {
    for (int j = y - r; j <= y + r; j++) {
      for (int i = x - r; i <= x + r; i++) {
        char c = a.rows[j - y + r][r + (flip ? x - i : i - x)];
        if (c == 'w' && i + j >= x + y - r / 2) pk_dot(i, j, GOLD);
        if (c == 'a' || c == 'b') pk_dot(i, j, ORANGE);
      }
    }
    if (y < PK_HUD) return;
    int s = pk.frame / 7 % 3;
    shine(x - r - 2, y - r + 1, s, GOLD);
    shine(x + r + 1, y + r - 1, 2 - s, GOLD);
  }
}
static void thrown(void) {
  int dt = timing(), x, y;
  int radius = 10 + pk_round(pk_clamp(-dt - 3, 0, 25) * 0.32f);
  if (g.age >= 60 && dt <= HIT) {
    int color = dt < -HIT ? LCD0 : dt < -PERFECT || dt > PERFECT ? CREAM : GOLD;
    for (int i = -1; i <= 1; i += 2) {
      int ax = mid() + radius * i;
      int ay = zone();
      pk_line(ax, ay - 3, ax, ay + 3, LCD4);
      pk_line(ax - i, ay - 3, ax - i, ay + 3, color);
      pk_line(ax, ay - 4, ax - i * 4, ay - 4, color);
      pk_line(ax, ay + 4, ax - i * 4, ay + 4, color);
    }
  }
  if (g.age < WINDUP) return;
  incoming(dt, &x, &y);
  int size = dt < -34 ? 0 : dt < -19 ? 1 : dt < -6 ? 2 : 3;
  shade(x, shadow_y(dt), 3 + size * 2, LCD4);
  if (dt < -25 && y < mound() + 1) pk_disc(x, y, 3 + size, LCD0);
  if (dt > 7) pk_art(PK_ART(MITT), mid() - 8, plate() - 9 + (HIT + BUFFER + 1 - dt) * 2, 0);
  ball(x, y, size, g.gold);
}

static void arc(int t, int *x, int *y) {
  float u = (float)t / g.duration;
  // A little sidespin keeps a drive visible as it passes the pitcher.
  float curve = homer() ? (g.shot > 0 ? -1 : 1) * 63 * u * u * (1 - u) : 0;
  *x = pk_round(pk_mix(g.from_x, g.to_x, u) + curve);
  if (homer()) {
    float h = (u * 2.0f - 1);
    *y = pk_round(19 + (h < 0 ? g.from_y - 19 : g.to_y - 19) * h * h);
  } else {
    float height = g.bunt ? 11 : g.dist * 0.54f;
    *y = pk_round(pk_mix(g.from_y, g.to_y, u) - height * 4 * u * (1 - u));
  }
}
static const char *const CRACK[] = {
  "............y....................",
  "............yy............y......",
  ".....y.......yy..........yy......",
  "......yy.....ywy.......yyy.......",
  ".......yyy....ywy.....ywy........",
  "........ywy...ywyy...ywwy....yyy.",
  ".........ywwyywwwyyyywwyyyyyyyy..",
  "...yy....ywwwwwwwwwwwwwwwwy......",
  "....yyyyyywwwwwwwwwwwwwwyy.......",
  ".....ywwwwwwwwwwwwwwwwwyy........",
  "......yywwwwwwwwwwwwwwwyyyyyy....",
  "........ywwwwwwwwwwwwwwwwwwwwyyy.",
  "........yywwwwwwwwwwwwwwyyyyyy...",
  ".......yywwwwwwwwwwwwwwwy........",
  "....yyywwwwwwwwwwwwwwwwwwy.......",
  ".yyyyyyyywwwwwwwwwwwwyywwyy......",
  ".......yywwyyywwwywwwy..yyyy.....",
  "......yywwy..ywwyy.ywwy....yy....",
  ".....yywy....ywy....ywy..........",
  ".....yyy....yywy.....ywy.........",
  "....yy......yyy.......yy.........",
  "...y........yy..........y........",
  "............y...................."
};
static void fly_ball(int pan_y) {
  int x, y;
  if (g.phase == LANDED) {
    if (g.target || g.age >= 40) return;
    int bounce = pk_round((40 - g.age) * 0.25f * pk_absf(pk_sin(g.age * 0.19f)));
    shade(g.to_x, g.to_y + 2, 4, LCD4);
    ball(g.to_x, g.to_y - bounce - 2, 0, g.gold);
    return;
  }
  if (g.age < 3 && !g.bunt) pk_art(PK_ART(CRACK), g.from_x - 16, g.from_y - 11, 0);
  int spacing = homer() ? 7 : 5;
  for (int t = 0; t + spacing <= g.age; t += spacing) {
    arc(t, &x, &y);
    if (homer()) y += pan_y - rise(t);
    if (homer() && y >= pan_y + 20 && y <= pan_y + 42 && pk_absf(x - mid()) < 24) continue;
    pk_box(x, y, 2, 2, LCD4);
    pk_dot(x, y, g.gold ? GOLD : CREAM);
  }
  arc(g.age, &x, &y);
  if (!homer()) shade(x, pk_round(pk_mix(plate(), g.to_y + 2, (float)g.age / g.duration)), 4, LCD3);
  int close = g.age < 38 || g.duration - g.age < 42;
  if (g.age >= 22 && y > 30) pk_disc(x, y, close ? 4 : 3, LCD0);
  ball(x, y, g.age < 5 ? 3 : g.age < 14 ? 2 : close ? 1 : 0, g.gold);
}

static void fireworks(void) {
  if (!celebrating()) return;
  int t = salute_age();
  for (int i = 0; i < 2; i++) {
    int age = (t + i * 51) % 76;
    int x = i ? pk.w - 25 : 24, y = 32 + (i * 9 + t / 76 * 5) % 13;
    if (age < 19) {
      int h = 102 - (102 - y) * age / 19;
      pk_box(x, h, 1, 6, GOLD);
      pk_dot(x, h, CREAM);
      continue;
    }
    age -= 19;
    if (age > 46) continue;
    int c = i ? AQUA : GOLD;
    float r = 2 + age * (1.17f - 0.016f * age);
    for (int j = 0; j < 12; j++) {
      float a = 0.5236f * j;
      float dx = pk_cos(a), dy = pk_sin(a);
      int sx = x + pk_round(r * dx), sy = y + pk_round(r * dy) + age * age / 170;
      if (age < 24) {
        int len = 2 + (24 - age) / 4;
        pk_line(sx - pk_round(dx * len), sy - pk_round(dy * len), sx, sy, i ? BLUE : ORANGE);
      }
      shine(sx, sy, age < 30 && ((age + j) % 8) < 6, c);
      if (pk.frame >= 80 * PK_FPS && age < 36 && j % 3 == 0)
        pk_art(PK_ART(STAR), sx - 4, sy - 4, 0);
    }
  }
}
static void scoreboard_hud(void) {
  pk_hud(0, 0, -1);
  for (int i = 1; i <= BALLS; i++) {
    int x = 6 + (i - 1) * 8;
    if (g.streak == BALLS && g.phase == LANDED && g.age >= 9 * i) {
      pk_art(PK_ART(STAR), x - 4, 0, 0);
    } else if (i < g.number || (i == g.number && g.phase != PITCH)) {
      pk_box(x - 1, 4, 3, 3, LCD2);
    } else {
      ball(x, 5, 1, i % 5 == 0);
      if (i == g.number) pk_box(x - 3, 9, 7, 1, LCD5);
    }
  }
  for (int j = 0; j < 3; j++) {
    int count = g.streak == BALLS ? 3 : g.streak ? (g.streak - 1) % 3 + 1 : 0;
    pk_art(PK_ART(STAR), 87 + j * 10, 0, j < count ? 0 : PK_FLASH(LCD2));
  }
}
static void points(int x, int y, int n) {
  int half = n >= 100 ? 12 : n >= 10 ? 9 : 6;
  x = (int)pk_clamp(x, half + 2, pk.w - half - 2) - half;
  y -= g.age / 2;
  for (int j = -1; j <= 1; j++)
    for (int i = -1; i <= 1; i++) {
      pk_sign(x+i, y+j, '+', LCD5);
      pk_num(x+6+i, y+j, n, LCD5);
    }
  pk_sign(x, y, '+', GOLD);
  pk_num(x+6, y, n, GOLD);
}
static void captions(void) {
  if (g.phase == MISSED) {
    int x = mid(), y = plate() - 9 - (g.age < 5 ? 2 * g.age : 10);
    pk_art(PK_ART(MITT), x - 8, y, 0);
    ball(x, y + 6, 1, g.gold);
    if (g.bonus) points(x + 18, y - 2, g.bonus);
    return;
  }
  if (g.phase == PITCH || (g.phase == FLIGHT && g.age < 12)) return;
  if (homer() && g.phase == LANDED && g.age >= rest() - 44) return;
  int x = mid();
  // On the shelf the real scoreboard disappears behind the title.
  if (pk.demo && pan() > 69) {
    pk_box(x - 22, pk.h - 47, 44, 11, LCD5);
    distance(x, pk.h - 45);
  }
  if (g.phase == LANDED && g.age < 40) {
    int amount = g.bonus ? g.bonus : g.dist * factor();
    int at = g.target == TRUCK ? truck(pk.frame) : g.to_x;
    points(at, g.to_y - (g.target ? 19 : 13), amount);
  }
  if (g.crossed && (g.phase == LANDED || g.age * 4 > g.duration * 3)) {
    pk_box(x - 35, 13, 70, 12, LCD5);
    pk_box(x - 37, 15, 74, 8, LCD5);
    pk_box(x - 31, 13, 62, 1, LCD3);
    for (int i = -1; i <= 1; i += 2)
      pk_art(PK_ART(STAR), x + i * 34 - 4, 14 + ((pk.frame / 9) & 1), 0);
    pk_say(W_HOME_RUN, 0, x, 15, 8, PK_MIDDLE, GOLD);
  }
}

static void draw(void) {
  int pan_y = pan();
  skyline(pan_y);
  if (pan_y) town();
  field(pan_y);
  batter(pan_y);
  fireworks();
  if (g.phase == PITCH) thrown();
  if (g.phase == FLIGHT || g.phase == LANDED) fly_ball(pan_y);
  pk_bits_draw(0, 0);
  captions();
  scoreboard_hud();
}

const PkGame pk_home_run = {
  "home-run", "HOME RUN", "Swing the phone or press {A} to hit the ball.", PK_REMOTE,
  .start = start, .step = step, .draw = draw, .bot = bot
};
