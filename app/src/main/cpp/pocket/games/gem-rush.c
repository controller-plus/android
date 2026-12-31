// Gem Rush. Positions are the runner's boots, the slimes' bellies and the centres of the stones.
#include "../pocket.h"

enum { GROUND = 114, LOW = 82, HIGH = 52, TOP = PK_HUD + 20,
       CHAIN = 135, REST = 42, DASH = 8, RELOAD = 47, STONES = 8, POPS = 6 };
static const float RUN = 1.4f, GRAVITY = .19f;
static const struct { int x, y, w; } ledge[] = {
  {10, LOW, 44}, {74, HIGH, 44}, {138, LOW, 44}
};
static const struct { int x, y; } site[] = {
  {25,101}, {62,101}, {96,101}, {130,101}, {167,101},
  {20,69}, {45,69}, {147,69}, {172,69}, {85,39}, {107,39},
  {64,57}, {128,57}, {32,38}, {160,38}
};
enum { SITES = sizeof site / sizeof *site };

typedef struct { int slot, big, age; } Gem;
typedef struct { float x, y; int dir, warn, hop, stride, close, squashedUntil; } Slime;
typedef struct { int x, y, points, ink, life; } Pop;
typedef struct {
  float x, y, vx, vy, stride;
  int face, land, grace, jumps, spring, dash, reload, jumpPress, dashPress;
  int hurt, safe, stop, time, age, rush, chain, streak, rest, bonus;
  Gem gems[STONES];
  int count, served, nextGold;
  Slime slime[2];
  int nextSlime, wave;
  Pop pop[POPS];
  int nextPop;
  int goal, hold, steer;
} Game;
static Game g;

// The cowl sits one pixel lower on a planted foot. Eyes and scarf move independently.
static const char *const hood[] = {
  ".....555555.....",
  "...55wwwwwa55...",
  "..5wwaaaaaaab5..",
  ".5waaaaaaaaabb5.",
  ".5waaab55555555.",
  "5waaab5bnnnnnnn5",
  "5aaab5bn55555555",
  "5aabb5n555555555",
  "5abbn5n555555555",
  ".5abb5n555555555",
  ".5bbb55n5555555.",
  "..55nbb5555555.."
};
static const char *const eyes[] = { "ww..ww", "ww..ww", "aa..aa" };
static const char *const wince[] = { "w....w", ".w..w.", "w....w" };
static const char *const stand[] = {
  "..5rrrrrrrrdd5..",
  "..5drrrddddd5...",
  "..5ab5baaww5b5..",
  "..5wb5baaww5w5..",
  "...55nnnbbb55...",
  "....5bn55nb5....",
  "...5aa55.5aa5...",
  "...5555..5555..."
};
static const char *const strideA[] = {
  "...5rrrrrrrrd5..",
  "..5ddrrrdddd5...",
  ".5wb55baawww55..",
  ".555nbbaawwb5...",
  ".5aa5nnnbbb555..",
  "5ab55nn55nnaaw5.",
  "555..55..555ab5.",
  "............55.."
};
static const char *const strideB[] = {
  "..5rrrrrrrrdd5..",
  "..5drrrdddd55...",
  "...5bbaaw55aw5..",
  "...5nnbbbba55...",
  "...5aa5nnnb5....",
  "...5555bnn5.....",
  "......5aaa5.....",
  "......55555....."
};
static const char *const strideC[] = {
  "...5rrrrrrrrd5..",
  "..5drrrddddd55..",
  "...5baaawww5aw5.",
  "..5bb55awwbb55..",
  ".55n5aw5nnb555..",
  "5aa55555bnn5aw5.",
  "5b5.....5555ab5.",
  ".5..........55.."
};
static const char *const leap[] = {
  "...5orrrrrrd5wa5",
  "..5drrrddddd5b5.",
  ".5ww5baawwwb55..",
  ".5ab5nnaawbb5...",
  "..555nnbb55555..",
  "..5abnn5555aw5..",
  ".5aa555...5ab5..",
  ".555.......55..."
};
static const char *const fall[] = {
  "5aw5rrrrrrrrd5w5",
  ".55drrrddddd5a5.",
  "...5bbaaawwb55..",
  "...5nnbbaawb5...",
  "....5nnbbbb5....",
  "....5aa55nn5....",
  "....555.5aa5....",
  "........5555...."
};
static const char *const crouch[] = {
  "..5rrrrrrrrdd5..",
  ".5dddrrrdddd55..",
  ".5ab5baawwbb5w5.",
  ".5ww5nnnnnn555..",
  "..55aa5555aa5...",
  "...5555..5555..."
};
static const char *const dive[] = {
  ".5555rrrrrrrrd55",
  "5wwb5ddrrddd55w5",
  "5aa55bbaawwwba55",
  ".555nnbbaaabb5..",
  "5aabnnnnn5555...",
  ".55555555......."
};
static const char *const knot[] = {
  ".....5555", "...55orrd", "..5rrrd55", "..5rd55..", ".5rd5....", ".555....."
};
static const char *const tailA[] = {
  "555.......55", "5or55..555or", ".5rrr55rrrrd", ".5drrrrodd55", "5r555dd555..", "55...55....."
};
static const char *const tailB[] = {
  "....5555..55", ".555oorr55or", "5rrrrrrrorrd", ".5dd5555dd55", "5r55....55..", "55.........."
};
static const char *const jewel[] = {
  "...5555555...",
  "..5wwwwaaa5..",
  ".5wwawaaabb5.",
  "5waabbbaabbn5",
  "5wwwwwwwaaab5",
  ".5ababwaabn5.",
  "..5abaabnb5..",
  "...5ababn5...",
  "....5ban5....",
  ".....5b5.....",
  "......5......"
};
static const char *const nugget[] = {
  "...5555555...",
  "..5wwwwyyy5..",
  ".5wwywyyyoo5.",
  "5wyyoooyyook5",
  "5wwwwwwwyyyo5",
  ".5yoyowyyok5.",
  "..5yoyyoko5..",
  "...5yoyok5...",
  "....5oyk5....",
  ".....5o5.....",
  "......5......"
};
static const char *const treasure[] = {
  "....555555555....",
  "...5wwwwwwyyy5...",
  "..5wwwyywyyyyo5..",
  ".5wwyyowywyyooo5.",
  "5wyyyooyyyyooyok5",
  "5wwwwwwwwwwwwyyy5",
  ".5ywoywwwwyoyyo5.",
  "..5yoyywwyyoyk5..",
  "...5yoywyyoyo5...",
  "....5ooyyyok5....",
  ".....5oyyok5.....",
  "......5oyo5......",
  ".......5o5.......",
  "........5........"
};
static const char *const jelly[] = {
  "....55555555....",
  "..55ssrrrrrr55..",
  ".5swwrrrrrrrrd5.",
  ".5wrr5rrrr5rrd5.",
  "5srrww5rr5wwrrd5",
  "5rrrww5rr5wwrrd5",
  "5rrrwwrrrrwwrrd5",
  "5rrrrr5555rrrdd5",
  ".5drrrrrrrrddd5.",
  ".5dddddddddddd5.",
  "5555555555555555"
};
static const char *const squeeze[] = {
  "....55555555....",
  "..55swwrrrrr55..",
  ".5swr55rr55rrd5.",
  "5srrww5rr5wwrrd5",
  "5rrrwwrrrrwwrrd5",
  "5drrrr5555rrrdd5",
  "5dddddddddddddd5",
  "5555555555555555"
};
static const char *const squashed[] = {
  "....555555555555....",
  "..55wrrrddddrrrr55..",
  ".5rrrwwrrrrrrwwrdd5.",
  "5rddddddddddddddddd5",
  "55555555555555555555"
};
static const char *const ears[] = {
  ".55.........55..",
  "5wr5.......5sr5.",
  "5ord5.....5ord5.",
  ".5ord5...5ord5..",
  "..5rr55555rr5...",
  "...5oorrrro5...."
};
static const char *const warning[] = {
  "....555555....",
  "..55oooooo55..",
  ".5orrrrrrrrd5.",
  ".5rrrrwwrrrd5.",
  "5rrrrrwwrrrrd5",
  "5rrrrrwwrrrrd5",
  "5rrrrrwwrrrrd5",
  "5rrrrrwwrrrrd5",
  "5rrrrrrrrrrrd5",
  ".5drrrwwrrdd5.",
  ".5dddrwwddd55.",
  "..5555dd5555..",
  ".....5dd5.....",
  "......55......"
};

// The skyline opens up between the two lower ledges, down to a strip of lake.
static const char *const cloud[] = {
  "............00000..................",
  "..........000000000................",
  ".........01111111110...0000........",
  ".....00001111111111100011110.......",
  "....011111111111111111111111000....",
  "..001111111111111111111111111110...",
  "01111111111111111111111111111111111",
  "...............222222222222........",
  "...........................111111.."
};
static const char *const wisp[] = {
  "...........0000............",
  ".........00000000..........",
  ".....000000000000000000....",
  "..000000000000000000000000.",
  "000000000000000000000000000",
  "..................11111...."
};
static const char *const sunset[] = {
  "............yyyyyyy............",
  ".........ywwwwwwwwwwwy.........",
  ".......ywwwwwwwwwwwwwwwy.......",
  "......ywwwwwwwwwwwwwwwwwy......",
  ".....ywwwwwwwwwwwwwwwwwwwy.....",
  "....ywwwwwwwwwwwwwwwwwwwwwy....",
  "...ywwwwwwwwwwwwwwwwwwwwwwwy...",
  "..ywwwwwwwwwwwwwwwwwwwwwwwwwy..",
  "..ywwwwwwwwwwwwwwwwwwwwwwwwwy..",
  ".ywwwwwwwwwwwwwwwwwwwwwwwwwwwy.",
  ".ywwwwwwwwwwwwwwwwwwwwwwwwwwwy.",
  ".ywwwwwwwwwwwwwwwwwwwwwwwwwwwy.",
  "ywwwwwwwwwwwwwwwwwwwwwwwwwwwwwy",
  "ywwwwwwwwwwwwwwwwwwwwwwwwwwwwwy",
  "ywwwwwwwwwwwwwwwwwwwwwwwwwwwwwy",
  "ywwwwwwwwwwwwwwwwwwwwwwwwwwwwwy",
  "ywwwwwwwwwwwwwwwwwwwwwwwwwwwwwy",
  "ywwwwwwwwwwwwwwwwwwwwwwwwwwwwwy",
  "ywwwwwwwwwwwwwwwwwwwwwwwwwwwwwy",
  ".yyyyyyyyyyyyyyyyyyyyyyyyyyyyy.",
  ".ywwwwwwwwwwwwwwwwwwwwwwwwwwwy.",
  ".yyyyyyyyyyyyyyyyyyyyyyyyyyyyy.",
  "..yyyyyyyyyyyyyyyyyyyyyyyyyyy..",
  "...............................",
  "...yyyyyyyyyyyyyyyyyyyyyyyyy...",
  "....yyyyyyyyyyyyyyyyyyyyyyy....",
  ".....sssssssssssssssssssss.....",
  "...............................",
  ".......sssssssssssssssss.......",
  ".........sssssssssssss.........",
  "............sssssss............"
};
static const char *const peak[] = {
  ".........................00............................",
  "........................0001...........................",
  ".......................000011..........................",
  ".....................000001111.........................",
  "....................000000111111.......................",
  "...................00010011111111......................",
  "..................0011000111211111.....................",
  "................00011000111222111111...................",
  "...............0011110011222221111111..................",
  ".............00011111001222222212111111................",
  "............00111111201122222222221111111..............",
  "..........00011111222011221222222222111111.............",
  "........001111111222111122122222222221111111...........",
  ".......11111111222211112222222222222222111112..........",
  ".....111111111222211111222222222222222221211222........",
  "...1111122111222111111222222222222222222222122222......",
  ".11111122111122111111222222222222222222222222222222....",
  "111112222111221111122222222222222222222222222222222222.",
  "1111222211111111112222222222222222222222222222222222222"
};
static const char *const pine[] = {
  "......5......",
  "......5......",
  ".....45......",
  ".....455.....",
  "....4455.....",
  "....45555....",
  "...4545555...",
  ".....455.....",
  "....44555....",
  "....45555....",
  "...4455555...",
  "..454555555..",
  ".45.55555.55.",
  "....44555....",
  "...4455555...",
  "...4555555...",
  "..445545555..",
  ".44555555555.",
  "45.5555555.55",
  "...55.5.55...",
  "......5......",
  "......5......"
};
static const char *const fir[] = {
  "....4....", "....4....", "...44....", "...444...", "..44444..", "....44...",
  "...444...", "..44444..", ".4444444.", "...444...", "..44444..", ".4444444.",
  "444444444", "..4.4.4..", "....4...."
};
static const char *const grove[] = {
  ".............3.........",
  ".............3.....3...",
  "...3..3.....333....3...",
  "...3..3..3..333...333..",
  "..333333.3.33333..333..",
  "..333333333.333..33333.",
  ".3333333333333333333333",
  "33333333333333333333333"
};
static const char *const glide[] = {"33...33","..333.."};
static const char *const flap[] = {"3.....3",".33.33.","...3..."};
static const char *const grass[] = {
  ".....2....", ".1...2..1.", "..2.12.2..", "2.222232.2", ".23333323."
};
static const char *const bloom[] = {
  "...y...", "..ywy..", "1..o...", ".2.3..1", ".223.2.", "..3322.", "...33.."
};
static const char *const sod[] = {
  "0000000000000000",
  "1111221111110111",
  "2223331122222223",
  "4344432133443234",
  "5455543255544345",
  "4555554555555455",
  "4533445554444554",
  "5434444543444554",
  "5444444554445545",
  "5544445555555545",
  "4555555444455554",
  "4544554444454454",
  "5554555445554555",
  "5555555555555555"
};
static const char *const earth[] = {
  "0000000000000000",
  "1111011112211101",
  "2322222123212222",
  "3433342234323443",
  "4543454355424554",
  "5545555455545533",
  "4555334555555443",
  "4553444445555444",
  "5544444455445544",
  "5554444553444555",
  "4555555554444544",
  "4544454455445544",
  "5544554445555554",
  "5555555555555555"
};
static const char *const rock[] = {
  "000000000000",
  "111011112211",
  "222232112322",
  "333443223433",
  "455554345554",
  "553335454435",
  "534445553445",
  "544455554455",
  "55555..55555"
};
static const char *const corner[] = {
  ".5000", "50111", "51222", "52343", "54354", ".5434", ".5544", "..555", "....5"
};
static const char *const ivy[] = {
  ".55.555..", "52353225.", "52355235.", ".535.55..", "..3535...", "..55.5...", ".5235....", ".535.....", "..5......"
};

static void glint(int x, int y, int r, int c) {
  pk_box(x - r, y, r * 2 + 1, 1, c);
  pk_box(x, y - r, 1, r * 2 + 1, c);
}

static void sky(void) {
  int t = g.age;
  pk_clear(LCD0);
  pk_box(0, PK_HUD, PK_W, 15, LCD3);
  pk_box(0, 26, PK_W, 12, LCD2);
  pk_box(0, 38, PK_W, 11, LCD1);
  static const uint8_t stars[][2] = {
    {4,18},{9,31},{25,14},{38,21},{49,16},{56,30},{63,22},{71,14},{83,28},
    {93,18},{100,24},{110,13},{119,21},{135,15},{145,24},{161,18},{177,14},{186,27}
  };
  for (int i = 0; i < (int)(sizeof stars / sizeof *stars); i++) {
    int k = (t / 8 + 13 * i) % 31;
    glint(stars[i][0], stars[i][1], k < 3, k < 6 ? CREAM : LCD1);
  }
  int drift = t / 10 % 240;
  pk_art(PK_ART(cloud), (drift + 54) % 240 - 40, 24, 0);
  pk_art(PK_ART(wisp), (drift + 116) % 240 - 40, 16, PK_FLASH(LCD2));
  pk_art(PK_ART(cloud), (drift + 198) % 240 - 40, 28, PK_FLIP_X);
  int sy = 43 + t / 720;
  pk_art(PK_ART(sunset), 121, sy - 15, 0);
  pk_art(PK_ART(wisp), 2, 39, 0);
  pk_art(PK_ART(wisp), 96 + t / 130, sy - 1, 0);
  pk_art(PK_ART(wisp), 144 + t / 160, sy + 4, 0);
  pk_box(55, 43, 15, 1, LCD0);
  pk_box(62, 41, 11, 1, LCD0);
  // A pair of swifts glides past the sun.
  for (int i = 0; i < 2; i++) {
    int x = 205 - ((t / 5 + 58) % 232) + i * 9;
    int y = 33 - i * 4 + pk_round(3 * pk_sin(t * .009f));
    int wing = (t / 7 + i) % 7;
    pk_art(wing < 2 ? PK_ART(flap) : PK_ART(glide), x - 3, y - 1 - (wing < 2), 0);
  }
}

typedef struct { int x, y; } Point;
static void slope(const Point *p, int c) {
  for (; p->x < PK_W; p++) {
    for (int x = p->x; x < p[1].x; x += 2) {
      int y = p->y + (p[1].y - p->y) * (x - p->x) / (p[1].x - p->x);
      pk_box(x, y, 2, GROUND - y, c);
    }
  }
}

static void valley(void) {
  static const Point far[] = {
    {0,48},{24,54},{42,49},{64,66},{78,56},{90,61},{108,55},{116,60},{130,55},{136,57},{160,45},{192,49}
  };
  static const Point middle[] = {
    {0,54},{16,65},{30,69},{44,68},{52,65},{58,66},{76,73},{82,72},{98,77},
    {106,80},{118,81},{130,76},{142,72},{156,73},{166,69},{178,66},{192,55}
  };
  static const Point bank[] = {
    {0,79},{14,86},{30,93},{52,91},{84,102},{104,105},{122,103},{144,96},{162,94},{182,85},{192,77}
  };
  sky();
  slope(far, LCD1);
  pk_art(PK_ART(peak), 32, 46, 0);
  pk_art(PK_ART(peak), -10, 38, 0);
  pk_art(PK_ART(peak), 143, 40, PK_FLIP_X);
  static const Point ridge[] = {
    {0,50},{12,57},{16,56},{24,53},{44,63},{60,65},{66,61},{76,65},{92,70},{104,67},
    {118,74},{138,65},{142,67},{154,60},{162,58},{168,56},{178,60},{192,54}
  };
  slope(ridge, LCD2);
  slope(middle, LCD3);
  pk_art(PK_ART(grove), 63, 70, 0);
  pk_art(PK_ART(grove), 81, 76, PK_FLIP_X);
  pk_art(PK_ART(grove), 118, 74, 0);
  pk_box(0, 89, PK_W, 19, LCD2);
  pk_box(68, 90, 76, 1, LCD1);
  pk_box(84, 92, 12, 1, LCD3);
  for (int i = 0; i < 5; i++) {
    int x = 117 + pk_round(4 * pk_sin(g.age * .026f + i * 3.4f));
    pk_box(x - 10 + i, 91 + i * 2, 21 - i * 3, 1, i == 0 ? GOLD : LCD0);
  }
  slope(bank, LCD4);
  for (int i = 0; i < 13; i++) {
    int x = i * 7, y = 84 + x / 4 + i % 3 * 2;
    pk_art(PK_ART(fir), x - 4, y - 14, 0);
    if (i < 11) pk_art(PK_ART(fir), PK_W - x - 4, y - 13 + i % 4, 0);
  }
  static const Point front[] = {
    {0,93},{32,102},{58,107},{92,111},{116,108},{136,110},{172,101},{192,94}
  };
  slope(front, LCD5);
  static const int trunks[][2] = {
    {1,81},{9,91},{25,106},{56,109},{76,114},{142,113},{158,108},{174,103},{188,91},{191,80}
  };
  for (int i = 0; i < (int)(sizeof trunks / sizeof *trunks); i++) {
    int x = trunks[i][0], y = trunks[i][1];
    pk_box(x, y - 1, 1, GROUND - y + 1, LCD5);
    pk_art(PK_ART(pine), x - 6, y - 21, 0);
  }
}

static void islands(void) {
  for (int i = 0; i < 3; i++) {
    int x = ledge[i].x, y = ledge[i].y, w = ledge[i].w;
    pk_art(PK_ART(grass), x + 4, y - 4, (g.age / 44 + i) & 1);
    pk_art(PK_ART(grass), x + w - 10, y - 3, 0);
    pk_box(x + 2, y - 1, w - 4, 8, LCD5);
    for (int j = 4; j < w - 4; j += 12) pk_art(PK_ART(rock), x + j, y, j == 16 ? PK_FLIP_X : 0);
    pk_art(PK_ART(corner), x, y, 0);
    pk_art(PK_ART(corner), x + w - 5, y, PK_FLIP_X);
    pk_art(PK_ART(ivy), x + (i == 0 ? 26 : 8), y + 5, i & 1);
  }
  for (int i = 0; i < PK_W / 16; i++)
    pk_art(i % 3 ? PK_ART(sod) : PK_ART(earth), i * 16, GROUND, i & 1);
  static const int tufts[] = {-3, 11, 38, 46, 81, 109, 132, 151, 184};
  for (int i = 0; i < 9; i++)
    pk_art(PK_ART(grass), tufts[i], GROUND - 5 + i % 3, (g.age / 45 + i) & 1);
  pk_art(PK_ART(bloom), 6, GROUND - 7, 0);
  pk_art(PK_ART(bloom), 43, GROUND - 7, 0);
  pk_art(PK_ART(bloom), 106, GROUND - 7, PK_FLIP_X);
  pk_art(PK_ART(bloom), 179, GROUND - 7, PK_FLIP_X);
}


// The left and right edges meet. Shortest distance also works for picking things up.
static float across(float dx) {
  return dx > PK_W / 2 ? dx - PK_W : dx < -PK_W / 2 ? dx + PK_W : dx;
}

static int gemY(int slot) {
  return site[slot].y + pk_round(1.5f * pk_sin(g.age * .07f + slot * 1.7f));
}

static void place(int index) {
  int choices[SITES], n = 0, big = 0;
  unsigned occupied = 0;
  for (int j = 0; j < g.count; j++) {
    occupied |= 1u << g.gems[j].slot;
    if (j != index && g.gems[j].big) big = 1;
  }
  for (int i = 0; i < SITES; i++) {
    if (pk_absf(across(site[i].x - g.x)) < 23 && pk_absf(site[i].y - g.y + 10) < 21) continue;
    if (!(occupied & (1u << i))) choices[n++] = i;
  }
  // One time gem at a time. Even a perfect route spends more time than it earns.
  int gold = ++g.served >= 5 && !big && g.age >= g.nextGold && !g.rush;
  if (gold) g.served = 0;
  // The first three stones trace a run and a jump onto the middle island.
  int opening = gold && !g.nextGold && g.gems[index].slot == 6;
  g.gems[index] = (Gem){ opening ? 10 : choices[pk_range(0, n - 1)], gold, 0 };
}

static void extraPair(void) {
  for (int k = 0; k < 2; k++) {
    place(g.count);
    g.count++;
  }
}

static void start(void) {
  g = (Game){ .x = 21, .y = LOW, .land = 1, .face = 1, .grace = 5,
              .time = 60 * PK_FPS, .nextSlime = 6 * PK_FPS, .goal = -1,
              .gems = { {6,0,20}, {9,0,20}, {7,0,20}, {2,0,20} },
              .served = 4, .count = 4 };
}

static void popup(int x, int y, int points, int ink) {
  g.pop[g.nextPop] = (Pop){x, y, points, ink, 38};
  g.nextPop = (g.nextPop + 1) % POPS;
  pk_add(points);
}

static void collect(void) {
  for (int i = 0; i < g.count; i++) {
    Gem *gem = &g.gems[i];
    gem->age++;
    int x = site[gem->slot].x, y = gemY(gem->slot);
    float dx = across(x - g.x), dy = y - g.y + 10;
    if (g.hurt || dx * dx + dy * dy > (gem->big ? 225 : 169)) continue;
    g.chain = CHAIN;
    g.rest = 0;
    int bonus = ++g.streak % 3 == 0;
    int points = 1 + 2 * (g.rush + gem->big + bonus);
    if (gem->big) {
      g.time += 3 * PK_FPS;
      g.nextGold = g.age + 6 * PK_FPS;
      g.bonus = 54;
      g.stop = 2;
    }
    int bright = gem->big || g.rush || bonus;
    // When climbing through a diamond, let the points rise beside the hood.
    int label = g.vy < -.5f ? pk_round(g.x) - 14 * g.face : x;
    popup(label, y - 16, points, bright ? GOLD : CREAM);
    pk_burst(x, y, bright ? 13 : 8, 1.35f, bright ? GOLD : AQUA, CREAM);
    pk_sound(gem->big ? S_POWER : bright ? S_GEM : S_COIN);
    pk_buzz(bright ? PK_MEDIUM : PK_LIGHT);
    place(i);
  }
}

// Feet catch an edge a few pixels before the runner's centre gets there.
static int support(float x, float from, float to) {
  for (int i = 0; i < 3; i++)
    if (from <= ledge[i].y && to >= ledge[i].y &&
        x > ledge[i].x - 3 && x < ledge[i].x + ledge[i].w + 3) return i + 1;
  return to >= GROUND ? 4 : 0;
}

static int height(int floor) {
  return floor == 4 ? GROUND : ledge[floor - 1].y;
}

static void move(const PkPad *p) {
  if (g.safe) g.safe--;
  if (g.hurt) g.hurt--;
  if (g.dash) g.dash--;
  if (g.reload) g.reload--;
  if (g.spring) g.spring--;
  int dir = !!(p->keys & PK_RIGHT) - !!(p->keys & PK_LEFT);
  if (!dir && pk_absf(p->lx) > .23f) dir = p->lx > 0 ? 1 : -1;
  if (!g.dash && !g.hurt) {
    if (dir) g.face = dir;
    if (g.dashPress && !g.reload) {
      g.dash = DASH;
      g.reload = RELOAD;
      g.dashPress = 0;
      g.vy = 0;
      pk_puff(g.x - 6 * g.face, g.y - 5, 4, LCD0);
      pk_sound(S_WHOOSH);
      pk_buzz(PK_LIGHT);
    }
    if (g.jumpPress && (g.grace || g.jumps < 2)) {
      int second = !g.grace;
      g.jumps = second ? 2 : 1;
      g.grace = g.jumpPress = g.land = g.spring = 0;
      g.vy = second ? -3.72f : -4.04f;
      pk_puff(g.x, g.y - 1, 4, second ? AQUA : LCD0);
      pk_sound(second ? S_BOUNCE : S_JUMP);
    }
  }
  if (g.jumpPress && !(p->pressed & PK_A)) g.jumpPress--;
  if (g.dashPress && !(p->pressed & PK_B)) g.dashPress--;
  // Brake quickly. A reversal starts moving the other way on the very first frame.
  if (g.hurt) g.vx = -g.face * .96f;
  else if (g.dash) g.vx = g.face * 4.0f;
  else {
    if (g.vx * dir < 0) g.vx = 0;
    g.vx = pk_toward(pk_clamp(g.vx, -RUN, RUN), dir * RUN, dir ? .76f : .92f);
  }
  g.x += g.vx;
  if (g.x < 0) g.x += PK_W;
  if (g.x >= PK_W) g.x -= PK_W;
  g.stride += pk_absf(g.vx);

  float old = g.y;
  if (!g.dash) {
    float gravity = GRAVITY;
    if (!(p->keys & PK_A) && g.vy < -1.5f && g.jumps && !g.hurt) gravity = .46f;
    g.vy = pk_minf(5.2f, g.vy + gravity);
    g.y += g.vy;
    if (g.y < TOP) { g.y = TOP; g.vy = 0; }
  }
  int was = g.land;
  g.land = g.vy >= 0 ? support(g.x, old, g.y) : 0;
  if (g.land) {
    g.y = height(g.land);
    if (!was && g.vy > 1.5f) {
      g.spring = 5;
      pk_puff(g.x, g.y - 1, 4, LCD1);
      if (g.vy > 3.6f) pk_sound(S_MOVE);
    }
    if (dir && !g.dash && g.age % 7 == 0) pk_puff(g.x - dir * 5, g.y - 1, 1, LCD1);
    g.vy = 0;
    g.jumps = 0;
    g.grace = 5;
  } else {
    if (!was && g.grace) g.grace--;
    if (!g.grace && !g.jumps) g.jumps = 1;
  }
}

static void announce(Slime *s, int dir, int hop) {
  *s = (Slime){ .x = dir > 0 ? -8 : PK_W + 8, .y = GROUND,
                .dir = dir, .warn = 75, .hop = hop };
  pk_sound(S_TICK);
}

static void contact(Slime *s) {
  float dx = pk_absf(s->x - g.x), gap = s->y - g.y;
  if (g.safe) return;
  if (dx <= 11 && gap < 9 && gap > -17) {
    int x = pk_round(s->x), y = pk_round(s->y);
    if (g.dash || (g.vy > 0 && gap >= 3)) {
      if (!g.dash) {
        g.vy = -4.4f;
        g.land = g.grace = 0;
        g.jumps = 1;
      }
      g.stop = 3;
      s->squashedUntil = g.age + 9;
      s->dir = 0;
      pk_burst(x, y - 4, 15, 1.55f, RED, GOLD);
      popup(x, y - 16, g.rush ? 4 : 2, GOLD);
      pk_sound(S_BOUNCE);
      pk_buzz(PK_MEDIUM);
    } else {
      g.hurt = 10;
      g.safe = 120;
      g.stop = 4;
      g.face = s->x > g.x ? 1 : -1;
      g.vy = -2.3f;
      g.land = g.grace = g.streak = g.chain = 0;
      g.time -= PK_FPS;
      g.bonus = -48;
      s->close = 0;
      pk_burst(g.x, g.y - 9, 11, 1.55f, AQUA, CREAM);
      if (pk.score) popup(pk_round(g.x), pk_round(g.y) - 29, -1, RED);
      pk_sound(S_HURT);
      pk_buzz(PK_HEAVY);
    }
  } else if (dx <= 9 && !g.land && gap >= 9 && gap < 18 && !s->close) {
    // Pay only after both feet cleared it. A stomp already pays twice as much.
    s->close = 1;
  } else if (s->close == 1 && dx > 14) {
    s->close = 2;
    popup(pk_round(g.x), pk_round(g.y) - 29, g.rush ? 3 : 1, CREAM);
    pk_burst(g.x, g.y, 5, .7f, GOLD, CREAM);
    pk_sound(S_COIN);
    pk_buzz(PK_LIGHT);
  }
}

static void danger(void) {
  if (g.age >= g.nextSlime && !g.slime[0].dir && !g.slime[1].dir) {
    int hop = 0;
    if (g.age >= 20 * PK_FPS) hop = g.wave++ % 2 == 0;
    announce(&g.slime[0], pk_chance(.5f) ? 1 : -1, hop);
  }
  for (int i = 0; i < 2; i++) {
    Slime *s = &g.slime[i];
    if (!s->dir) continue;
    if (s->warn) {
      if (--s->warn == 18) pk_sound(S_TICK);
      if (s->warn < 30 && s->warn >= 18) s->x += s->dir * .5f;
      if (!s->warn && i == 0 && g.age >= 45 * PK_FPS)
        announce(&g.slime[1], s->dir, !s->hop);
      continue;
    }
    s->x += s->dir * pk_minf(1.48f, .5f + g.age / 6000.0f);
    s->stride = (s->stride + 1) % 84;
    if (s->hop && s->stride >= 36 && s->stride < 76) {
      float t = (s->stride - 36) * .05f - 1;
      s->y = GROUND - 21 * (1 - t * t);
      if (s->stride == 36) pk_puff(s->x, GROUND - 2, 3, LCD2);
    } else s->y = GROUND;
    if (s->x < -9 || s->x > PK_W + 9) s->dir = 0;
    else contact(s);
    if (!s->dir) g.nextSlime = g.age + (int)pk_maxf(96, 240 - g.age / 18.0f);
  }
}

static void step(const PkPad *p) {
  if (p->pressed & PK_A) g.jumpPress = 6;
  if (p->pressed & PK_B) g.dashPress = 6;
  g.age++;
  g.time--;
  if (g.bonus) g.bonus += g.bonus < 0 ? 1 : -1;
  if (g.stop) g.stop--;
  else {
    pk_bits_step();
    for (int i = 0; i < POPS; i++) if (g.pop[i].life) g.pop[i].life--;
    move(p);
    if (g.chain) {
      if (!g.land) g.rest = 0;
      else if (++g.rest >= REST) g.chain = 1;
      if (!--g.chain) g.streak = 0;
    }
    danger();
    collect();
  }
  if (g.time <= 0) {
    g.time = 0;
    pk_buzz(PK_MEDIUM);
    pk_over();
  } else if (g.time <= 10 * PK_FPS && !g.rush) {
    g.rush = 1;
    extraPair();
    pk_sound(S_POWER);
    pk_buzz(PK_MEDIUM);
  }
  if (g.age == 80 * PK_FPS && g.time > 0) {
    extraPair();
    pk_burst(PK_W / 2, 28, 22, 1.7f, CREAM, GOLD);
    pk_sound(S_WIN);
  }
}

static void shadow(int x, int y, int r) {
  int floor = height(support(x, y, GROUND));
  r -= (floor - y) / 15;
  if (r > 1) {
    pk_dim(x - r, floor, 2 * r, 1);
    pk_dim(x - r + 2, floor + 1, 2 * r - 4, 1);
  }
}

// A pale rim separates dark ink from the firs at the foot of the valley.
static void rim(PkArt a, int x, int y, int flags, int ink) {
  int f = flags | PK_FLASH(ink);
  pk_art(a, x - 1, y, f);
  pk_art(a, x + 1, y, f);
  pk_art(a, x, y - 1, f);
  pk_art(a, x, y + 1, f);
}

static void runner(int x) {
  int y = pk_round(g.y), dir = g.face, flip = dir < 0;
  int moving = g.land && pk_absf(g.vx) > .25f;
  int k = (int)(g.stride / 5) % 4;
  int bob = moving ? (k & 1) : g.land && (g.age / 36) % 2;
  int wind = !g.land || moving || g.age % 157 > 131;
  PkArt feet = PK_ART(stand);
  if (g.hurt) feet = PK_ART(fall);
  else if (g.dash) feet = PK_ART(dive);
  else if (!g.land) feet = g.vy <= 0 ? PK_ART(leap) : PK_ART(fall);
  else if (g.spring) feet = PK_ART(crouch);
  else if (moving) feet = k == 0 ? PK_ART(strideA) : k == 2 ? PK_ART(strideC) : PK_ART(strideB);
  PkArt tail = !wind ? PK_ART(knot) : (g.age / 6) % 2 ? PK_ART(tailA) : PK_ART(tailB);
  int fx = x - 8, fy = y - feet.h, hx = fx + (g.dash ? dir * 3 : moving ? dir : 0);
  int hy = fy - 12 + bob + !!g.dash;
  int tx = x + (flip ? 4 : -4 - pk_art_w(tail)), ty = fy - (wind ? 1 : 0);
  shadow(x, y, 8);
  if (g.dash) {
    for (int i = 0; i < 3; i++) {
      int length = 11 + i * 4;
      pk_box(x + (flip ? 6 : -6 - length), hy + 4 + i * 4, length, 2, i == 1 ? AQUA : CREAM);
    }
  }
  if (y > LOW || g.safe || g.dash) {
    int ink = g.safe && g.age / 7 % 2 ? AQUA : g.dash ? CREAM : LCD0;
    rim(tail, tx, ty, flip, ink);
    rim(feet, fx, fy, flip, ink);
    rim(PK_ART(hood), hx, hy, flip, ink);
  }
  if (g.safe && !g.hurt) {
    int dx = pk_round(12 * pk_cos(g.age * .13f)), dy = pk_round(12 * pk_sin(g.age * .13f));
    glint(x + dx, y - 10 + dy, 1, CREAM);
    glint(x - dx, y - 10 - dy, 1, AQUA);
  }
  pk_art(tail, tx, ty, flip);
  pk_art(feet, fx, fy, flip);
  pk_art(PK_ART(hood), hx, hy, flip);
  int ex = hx + (flip ? 2 : 8);
  if (g.hurt) pk_art(PK_ART(wince), ex, hy + 7, 0);
  else if (g.dash) {
    pk_art(PK_ART(eyes), ex, hy + 7, 0);
    pk_dot(ex + !flip, hy + 7, LCD5);
    pk_dot(ex + 4 + !flip, hy + 7, LCD5);
  } else if (g.age % 178 > 171) {
    pk_box(ex, hy + 8, 2, 1, AQUA);
    pk_box(ex + 4, hy + 8, 2, 1, AQUA);
  } else pk_art(PK_ART(eyes), ex, hy + 7, 0);
}

static void stone(const Gem *gem) {
  int x = site[gem->slot].x, y = gemY(gem->slot);
  int k = (g.age + gem->slot * 17) % 88;
  PkArt a = gem->big ? PK_ART(treasure) : g.rush ? PK_ART(nugget) : PK_ART(jewel);
  int w = pk_art_w(a) / 2, h = a.h / 2;
  if (y > 90) rim(a, x - w, y - h, 0, LCD0);
  pk_art(a, x - w, y - h, 0);
  if (k < 24 || gem->big) glint(x - w, y - h + 1, k < 12 ? 2 : 1, CREAM);
  if (gem->big) {
    glint(x + w + 1, y + 1, k % 32 < 12 ? 2 : 0, CREAM);
    if (k < 32) glint(x - 5 + k / 3, y - 3, 1, CREAM);
  }
  if (gem->age < 10) glint(x + w - 1, y - gem->age / 2, 1, CREAM);
}

static void monster(const Slime *s) {
  int x = pk_round(s->x), y = pk_round(s->y);
  if (!s->dir) {
    if (s->squashedUntil > g.age) pk_art(PK_ART(squashed), x - 10, y - 5, 0);
    return;
  }
  if (s->warn) {
    // Keep the warning above a runner waiting at the entrance.
    int left = s->dir > 0 ? 1 : PK_W - 15;
    int top = GROUND - 34 + (s->warn / 10 % 2);
    if (s->hop) pk_art(PK_ART(ears), left - 1, top - 4, 0);
    rim(PK_ART(warning), left, top, 0, s->warn < 20 ? GOLD : LCD0);
    pk_art(PK_ART(warning), left, top, 0);
    if (s->warn >= 30) return;
  }
  int squat = s->hop ? (s->stride >= 19 && s->stride < 36) || s->stride >= 76 : s->stride % 21 < 6;
  PkArt a = squat ? PK_ART(squeeze) : PK_ART(jelly);
  shadow(x, y, 8);
  if (s->hop) rim(PK_ART(ears), x - 8, y - a.h - 4, 0, LCD0);
  rim(a, x - 8, y - a.h, 0, LCD0);
  if (s->hop) pk_art(PK_ART(ears), x - 8, y - a.h - 4, 0);
  pk_art(a, x - 8, y - a.h, 0);
}

static void mark(int x, int y, int value, int c) {
  pk_sign(x, y, value < 0 ? '-' : '+', c);
  pk_num(x + 6, y, value < 0 ? -value : value, c);
}

static void numbers(void) {
  for (int i = 0; i < POPS; i++) {
    const Pop *p = &g.pop[i];
    if (!p->life) continue;
    int x = (int)pk_clamp(p->x - 5, 1, PK_W - 13);
    int y = (int)pk_maxf(PK_HUD + 2, p->y - (38 - p->life) / 2);
    mark(x - 1, y - 1, p->points, LCD5);
    mark(x + 1, y - 1, p->points, LCD5);
    mark(x - 1, y + 1, p->points, LCD5);
    mark(x + 1, y + 1, p->points, LCD5);
    mark(x - 1, y, p->points, LCD5);
    mark(x + 1, y, p->points, LCD5);
    mark(x, y - 1, p->points, LCD5);
    mark(x, y + 1, p->points, LCD5);
    mark(x, y, p->points, p->ink);
  }
}

static void meters(void) {
  static const char *const mini[] = {
    "..55555..", ".5wwaaa5.", "5waaaaab5", "5wwwwwab5", ".5baaab5.", "..5bab5..", "...5b5...", "....5...."
  };
  static const char *const gold[] = {
    "..55555..", ".5wwyyy5.", "5wyyyyyo5", "5wwwwwyo5", ".5oyyyo5.", "..5oyo5..", "...5o5...", "....5...."
  };
  static const char *const chevron[] = {"55.55..", ".55.55.", "..55.55", ".55.55.", "55.55.."};
  pk_hud(0, 0, (g.time + 59) / 60);
  if (g.bonus) {
    pk_box(29, 1, 15, 9, LCD5);
    mark(31, 2, g.bonus < 0 ? -1 : 3, g.bonus < 0 ? RED : GOLD);
  }
  pk_art(PK_ART(chevron), 51, 3, g.reload ? PK_FLASH(LCD3) : 0);
  pk_box(60, 3, 19, 5, LCD5);
  pk_box(61, 4, (RELOAD - g.reload) * 17 / RELOAD, 3, AQUA);
  int lit = g.streak ? (g.streak - 1) % 3 + 1 : 0;
  for (int i = 0; i < 3; i++) {
    int x = 90 + 7 * i;
    pk_disc(x, 3, 2, LCD5);
    pk_disc(x, 3, 1, lit > i ? GOLD : LCD2);
  }
  float chain = pk_minf((float)g.chain / CHAIN, 1.0f - (float)g.rest / REST);
  pk_box(88, 7, 19, 2, LCD4);
  if (g.chain) {
    pk_box(88, 7, pk_round(chain * 19), 2, lit == 3 ? GOLD : LCD0);
    pk_sign(110, 2, 'x', LCD5);
    pk_num(116, 2, g.streak, LCD5);
  }
  int x = 173;
  for (int v = pk.score; v >= 10; v /= 10) x -= 6;
  pk_art(g.rush ? PK_ART(gold) : PK_ART(mini), x, 1, 0);
  if (g.rush) {
    pk_box(x - 16, 1, 15, 9, LCD5);
    pk_sign(x - 14, 2, 'x', GOLD);
    pk_num(x - 8, 2, 3, GOLD);
  }
}

static void draw(void) {
  valley();
  islands();
  if (g.rush) {
    for (int i = 0; i < 15; i++) {
      int x = (i * 43 + 13) % PK_W, y = PK_HUD + (g.age / 2 + i * 17) % (GROUND - PK_HUD);
      glint(x, y, (g.age / 13 + i) % 3 == 0, GOLD);
    }
  }
  for (int i = 0; i < g.count; i++) stone(&g.gems[i]);
  pk_bits_draw(0, 0);
  numbers();
  for (int i = 0; i < 2; i++) monster(&g.slime[i]);
  int x = pk_round(g.x);
  runner(x);
  if (x < 26) runner(x + PK_W);
  if (x > PK_W - 26) runner(x - PK_W);
  meters();
}

// Pick a visible stone and keep aiming for it. Going down costs a detour off the ledge.
static int target(void) {
  float best = 1000;
  int result = 0;
  for (int i = 0; i < g.count; i++) {
    int k = g.gems[i].slot;
    float dx = pk_absf(across(site[k].x - g.x)), dy = site[k].y + 10 - g.y;
    float cost = dx + .74f * pk_absf(dy) + (dy > 14 ? 19 : 0);
    if (g.gems[i].big) cost -= 48;
    if (g.y > 100 && site[k].y > LOW) cost += 22;
    if (cost < best) { best = cost; result = k; }
  }
  return result;
}

static void bot(PkPad *p) {
  int found = 0;
  for (int i = 0; i < g.count; i++) if (g.gems[i].slot == g.goal) found = 1;
  if (!found || g.age % 100 == 0) g.goal = target();
  float dx = across(site[g.goal].x - g.x), up = g.y - site[g.goal].y - 10;
  int leapNow = 0, boost = 0;
  if (g.land && g.land < 4 && up < -13) {
    int i = g.land - 1;
    // Aim beyond the lip by more than a steering adjustment plus the boot width.
    float left = ledge[i].x - 10 - g.x, right = left + ledge[i].w + 20;
    dx = pk_absf(left) + pk_absf(left - dx) < right + pk_absf(right - dx) ? left : right;
  } else if (g.land) {
    leapNow = (up > 10 && pk_absf(dx) < 66) || (g.land < 4 && pk_absf(dx) > 29);
  } else if (up > 12 && g.jumps < 2 && g.vy > -.3f && pk_absf(dx) < 52) leapNow = 1;

  for (int i = 0; i < 2; i++) {
    const Slime *s = &g.slime[i];
    if (!s->dir || s->warn || g.safe || g.y < 94) continue;
    float d = s->x - g.x;
    if (pk_absf(d) < 27 && d * s->dir < 0) {
      if (!g.reload) { boost = 1; dx = d; }
      else if (g.land) leapNow = 1;
    }
  }
  if (g.age % 6 == 0 || boost) g.steer = dx > 5 ? 1 : dx < -5 ? -1 : 0;
  if (g.steer) p->keys |= g.steer > 0 ? PK_RIGHT : PK_LEFT;
  if (!g.dash && !g.hurt && g.age) {
    if (boost || (!g.reload && g.vy > -.5f && pk_absf(dx) > 48 && pk_absf(up) < 12 && g.steer))
      p->keys |= PK_B;
    else if (leapNow && !g.hold) g.hold = up > 25 ? 19 : 12;
  }
  if (g.hold) {
    if (g.hold > 3) p->keys |= PK_A; // Release A before the next jump, even after a short fall.
    g.hold--;
  }
}

const PkGame pk_gem_rush = {
  "gem-rush", "GEM RUSH", "Arrows to run, {A} to jump, {B} to dash.", PK_GAMEPAD,
  .start = start, .step = step, .draw = draw, .bot = bot
};
