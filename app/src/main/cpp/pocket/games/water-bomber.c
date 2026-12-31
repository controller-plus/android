// WATER BOMBER. One trip round the valley is 960 pixels. All distances, including
// the water's, are measured on the ground, so a change of speed leaves it behind.
#include "../pocket.h"

// Flying boat, with the wing, eyelid, tank doors and propeller on separate cels.
static const char *const BOAT[] = {
  "...................555555555.........",
  "..555555.........55wwwwoorrr55.......",
  ".5wwoorr5.......5worrrrrrrrrrd5......",
  ".5rrrrrr5......5rr55555555555555.....",
  ".5rrwwrrd5.....5r5waaa5wwwwwwwa5.....",
  ".5rwwwwrd5....5r5waabb5wwww55wwa5....",
  ".5rwwwwrrd55555r5abbbn5www5w55wa5....",
  ".5drwwrrrrwwwwrr5bbnnn5www5555wa5....",
  "55555555rrrrrrrrr555555aww5555ab5....",
  "5wwoorrr555rrrrrrrrrooo5aaw55ab5r55..",
  ".5555555rrr555rrrrrrrrrr5555555orrd5.",
  ".......5drrooo55rrrrrrrrrrrrrrrrrrd5.",
  "........55doyyyoorrrrrrrrrrr5rrrrrd5.",
  "..........5ddyyyyyyyyrrrrrrrr5555d5..",
  "...........5dddddddddyyyyyyyyyyyd5...",
  "...........5www0000000ddddddddd55....",
  "............5waaaaaaaaaaa000055......",
  "............5abbbbbbbbbbbbn25........",
  ".............5bbbbbbbbbbnn25.........",
  "..............5nnnnnnnnn555..........",
  "...............555555555............." };
static const char *const CLIMB[] = {
  "....................555555555........",
  "..................55wwwooorrr55......",
  ".................5worrrrrrrrrrd5.....",
  "................5rr5555555555555.....",
  "................5r5waa5wwwwwwwa5.....",
  "...............5r5waab5wwww55wwa5....",
  "..55555........5r5aabb5www5w55wa5....",
  ".5wworr5.......5r5bbbn5www5555wa5....",
  ".5rrrrrr5.....5rr5bnnn5aww5555ab55...",
  ".5rrwwrrd5..55rrrr55555aaaw55ab5or5..",
  ".5rwwwwrr555wwrrrrrrooo55555555orrd5.",
  ".5rwwwwrrrwwrrrrrrrrrrrrrrrrrrrrrrd5.",
  ".5drwwrrrrrrrrrrrrrrrrrrrrrr5rrrrd5..",
  "55555555rrrrrrrrrrrrrrrrrrrrr5555d5..",
  "5wwoorrr555rrrrrrrrrrrrrryyyyyyyd5...",
  ".5555555rrr555rryyyyyyyyydddddd55....",
  "........55drrrryddddddd00000055......",
  "..........55dddwwwaaaaaaaaa55........",
  "............55waaaaaaaaaab5..........",
  ".............5abbbbbbbbbn5...........",
  "..............5bbbbbbnnn5............",
  "...............5nnnn5555.............",
  "................5555................." };
static const char *const DIVE[] = {
  "..555555.............................",
  ".5wwoorr5............................",
  ".5rrrrrr5............................",
  ".5rrwwrr5........5555555.............",
  ".5rwwwwrd5.....55wwwwooo555..........",
  ".5rwwwwrd555..5worrrrrrrrrr555.......",
  ".5drwwrrrrww555rr55555555rrrrd5......",
  "55555555rrrwwrrr5waaaa5ww5555555.....",
  "5wwoorrr555rrrr5waabbb5wwww55wa5.....",
  ".5555555rrr555r5abbbbn5www5w55wa5....",
  ".......5ddrrrrr5bbnnnn5www5555wa5....",
  "........55dyrrr55555555aww5555ab5....",
  "..........5dyyyorrrrooo5aaw55ab5r55..",
  "...........5ddyyyyyrrrrr5555555orrd5.",
  "............5wddddyyyyrrrrrrrrrrrrd5.",
  "............5aw000ddddyyorrr5rrrrrd5.",
  ".............5aaaaaaaaddyyorr5555d5..",
  ".............5abbbbbbbbaaddyyyyyd5...",
  "..............5nbbbbbbbbbb0000555....",
  "...............55nnnnnnnnn2255.......",
  ".................55555555555........." };
static const char *const WING[] = {
  "........5555555555", ".....555wwoooorrr5", "..555woorrrrrrrrd5",
  ".5wwoorrrrrrrdd55.", "5wwrrrrrrdddd55...", "5rrrrdddd5555.....", ".55555555........." };
static const char *const WING_UP[] = {
  ".5555555555.......", "5wwwwoooooo5555...", "5oorrrrrrrrrrrr555",
  ".5rrrrrrrrrrrrrrd5", "..5555dddddddddd55", "......5555555555.." };
static const char *const WING_DOWN[] = {
  "...........5555555", ".........55worrrr5", ".......55worrrrrd5",
  ".....55worrrrrdd5.", "...55worrrrddd55..", ".55worrrrdd555....",
  "5worrrddd55.......", "5rrrdd555.........", ".55555............" };
static const char *const BLADE[] = {
  ".55.", "5wy5", "5wy5", "5035", "5035", ".535", ".535", ".55.",
  ".55.", ".55.", "535.", "535.", "5035", "5035", "5oy5", "5oy5", ".55." };
static const char *const SPIN[] = {
  "..55.", ".5wy5", ".5035", "..53.", "..55.", "..55.", ".35..", "5035.", "5oy5.", ".55.." };
static const char *const HUB[] = { "5555..", "5wyy5.", "5yooo5", "5ook5.", "5555.." };
static const char *const GRIN[] = { "wwwwwww", "www555w", "ww55w55", "wwwwwww", "awwwwwa" };
static const char *const BLINK[] = { "aaaaaaa", "bbbbbbb", "5555555", "wwwwwww", "awwwwwa" };
static const char *const WINCE[] = { "ww55www", "www55ww", "wwww55w", "www55ww", "aw55wwa" };

static const char *const FIR[] = {
  "........5........",
  ".......515.......",
  ".......525.......",
  "......51235......",
  ".....5122335.....",
  ".....5223345.....",
  "....512334445....",
  "...51224434445...",
  "...55443245555...",
  ".....5122345.....",
  "....511232345....",
  "...51223333445...",
  "..5122344333445..",
  "..5234443344445..",
  ".554452334454455.",
  "...55122334555...",
  "...51223333445...",
  "..5112334333445..",
  ".512234443334445.",
  "51233443234445445",
  "52344523444454555",
  "55445544444555...",
  "..55.5544555.....",
  ".......525.......",
  ".......535.......",
  "......53345......" };
static const char *const SPRUCE[] = {
  "......5......", ".....515.....", ".....525.....", "....51235....",
  "...5123345...", "..512233445..", "..554344455..", "...512345....",
  "..51223345...", ".5123343445..", ".5444324445..", "..55123455...",
  "..51233345...", ".5122343445..", "512343344445.", "5344234444445",
  "5555444554455", "....555..55..", ".....535.....", "....53445...." };
static const char *const SNAG[] = {
  ".......55....", "......545....", "......55.....", ".5....55...5.",
  ".55...55..55.", "..55.545.55..", "...5555555...", "....5555.....",
  ".....545.....", "..5..545..5..", "..55554555...", "....5555.....",
  ".....545.....", "....54455....", "...5545555..." };
static const char *const SHOOT[] = {
  "......11.", "....51235", "115.5235.", "5235525..", ".55555...", "....5....", "....5...." };
static const char *const LODGE[] = {
  "........555........5555...",
  ".......5ww055......5005...",
  "......5w012225555555335...",
  ".....5w00533333333353355..",
  "....5w0550522222222222345.",
  "...5w05ww50533333333333345",
  "..5w0505505052222222222235",
  ".5w05052250505333333333335",
  "5w050005500050544444444445",
  "55555555555555555555555555",
  "..52222222222533333333345.",
  "..51055550111545555553445.",
  "..5205wy50222545y55y53345.",
  "..51055550111545y55y53445.",
  "..52254452222545555553345.",
  "..51054350111543333333445.",
  "..52254352222544444444445.",
  "..51054350111543333333445.",
  ".555555555555555555555555." };
static const char *const CHALET[] = {
  "....5555.....55...........",
  "....5005....5005..........",
  "....5335...501205.........",
  "....53355550112205555.....",
  "...55550000115522000255...",
  "..5011111111505222111235..",
  ".501122333315552223322345.",
  "50000000000000000000000005",
  "55555555555555555555555555",
  "..5111111111111111111225..",
  "..5255555215555215555345..",
  "..515y5y5115yy5115y5y525..",
  "..525y5y5215555215y5y535..",
  "..5155555115345115555525..",
  "..5222222215345222222345..",
  "..5111111115045111111225..",
  "..5222222215345222222345..",
  "..5111111115345111111225..",
  ".555555555555555555555555." };
static const char *const SAPLING[] = {
  ".....5.....", "....515....", "....525....", "...51235...",
  "..5122345..", "..5543455..", "...51235...", "..5123345..",
  ".512334345.", "51234433445", "55443344555", "..5544455..",
  "....555....", "....535....", "....535....", "...53445..." };
static const char *const PERSON[] = {
  "..5555..", ".5yyy55.", ".5oyyyy5", ".5s5s55.", ".5sss5..", "..555...",
  ".5w0w5..", "5s5005s5", ".555555.", "..5..5.." };
static const char *const TOWER[] = {
  ".........5.........", "........555........", "......5502255......",
  "....55002233355....", "..550002223334455..", ".55555555555555555.",
  "...5ww5050050055...", "...5wa505a05a055...", "...5aa505aa5aa55...",
  "...5bb535bb5bb55...", "5555555555555555555", "5..5333333344455..5",
  "5555555555555555555", "..500000002222225..", "..555555555555555..",
  "....525.....545....", "....5355...5545....", "....535.5.5.545....",
  "....535..5..545....", "...525..5.5..545...", "...535.5...5.545...",
  "...5355.....5545...", "...5555555555555...", "...5255.....5545...",
  "..525..5...5..545..", "..535...5.5...545..", "..535....5....545..",
  "..535...5.5...545..", ".525...5...5...545.", ".535..5.....5..545.",
  ".535.5.......5.545.", ".5355.........5545.", "55555.........55555" };

static const char *const FIRE[] = {
  ".........d.......",
  "........dyd......",
  ".......drod......",
  ".......drrrd.....",
  "...d..drorrd.....",
  "..dod.droyrd.....",
  "..drrdrooyord..d.",
  "..dorrroyyord.dod",
  ".droorroyyyordord",
  ".droooyyyyyorrord",
  "drroyyyywyyyoord.",
  "droyyoywwyyyoord.",
  "droyyywwwyyyoyord",
  "doyyywwwwwyyyyord",
  ".doyywwwwwyyyoord",
  ".drooywwwyyyoord.",
  "..drrooyyyorrdd..",
  "....ddddddddd...." };
static const char *const FLAME_HIGH[] = {
  "......d..........",
  "......dd.........",
  ".....dord........",
  ".....drrd........",
  "....droord...d...",
  "....droyrd..dod..",
  ".d..drooord.drd..",
  ".d.droooyyrdrord.",
  ".drdrooyyyoorord.",
  "droooyyyyyooyord.",
  "drooyyywyyooyyord",
  "drooyywwwyyyoyord",
  "droyyywwwyyyyoord",
  "drooywwwwwyyyoord",
  ".doyywwwwwwyyord.",
  ".drooywwwwyyord..",
  "..drrooyyyorrd...",
  "....ddddddddd...." };
static const char *const FLARE[] = {
  "...d......d..", "..dod....drd.", "..drd...drod.", "..drrd.drood.",
  "...drodroyrd.", ".d.drooyyord.", "drodroywyoord", "droooywwyyord",
  "droyoywwyyord", "doyyywwwyyoor", ".doywwwwyyord", ".droyyyyyoord",
  "..drooooorrd.", "...dddddddd.." };
static const char *const SPARK[] = {
  "....d..", "...dod.", ".d.drd.", "dodood.", "droyord", "doyyyod", ".doyod.", "..ddd.." };
static const char *const SMOKE[] = {
  "...3333....", "..322223...", ".322333333.", "32233333443",
  "32333333343", ".333334443.", "...34443..." };
static const char *const STEAM[] = {
  "...000....", ".00www0...", "0wwwwww00.", "0wwwwwwww0", ".0wwwwww00", "..000000.." };
static const char *const DROP[] = {
  "...n...", "..nan..", "..nwn..", ".nwaab.", "nwwaabn", "nwaabbn", "naabbbn", ".nbbbn.", "..nnn.." };
static const char *const POUR[] = {
  "..nabn..", ".nwaabn.", ".nwaabn.", "nwwaaabn", "nwabbbbn", ".nabbnn.", "..nnn..." };
static const char *const SPLASH[] = {
  "....w.............w....",
  ".....wa......w...aw....",
  "w.....wa.....a..aw....w",
  ".wa...wwa...aw..aw..aw.",
  "..wwaaawwa..aw.awaaaw..",
  "...bawwawwawwwawwwab...",
  "....baawwwwwwwwaaab....",
  ".......baaaaaaab......." };
static const char *const WAKE[] = {
  "....w.......................", ".....wa.....w...............", "w.....wa....................",
  ".wa...wwa....wa.............", "..ww...wwa...wwa.....w......", "...wwa..wwaa..wwa...wa......",
  "....wwaaawwwaawwwaaaawa...w.", ".wwaaawwwwwwwwwwwwwwwwwwwwa.", "....aabaaaaawwwwaaaawwwwwwaa" };
static const char *const CLOUD[] = {
  ".................0000000....................",
  "...............00000000000..................",
  "..............0000000000000.................",
  "........00000000000000000000................",
  "......000000000000000000000000000...........",
  ".....000000000000000000000000000000.........",
  "..00000000000000000000000000000000000.......",
  "00000000000000000000000000000000000000000...",
  "............00000000000000000000000000000000" };
static const char *const RIDGE[] = {
  "..............2.........", "....2........22.........", "....2........222........",
  "...222......2222.....2..", "...222..2...22222...22..", ".2.222..2..222222...222.",
  ".222222222.2222222.2222.", "222222222222222222222222", "222222222222222222222222" };
static const char *const BANK[] = {
  "000001000000000000001000", "111111111221111111111111",
  "222222221233322222211222", "333233333344333233333333",
  "444334344444444344433444", "554444443444554445544555",
  "455544455555455555555544", "444555555444445554445444" };
static const char *const STONE[] = {
  "...33444444.....", "..3223333344....", ".333333444445...",
  "33334444444555..", ".44444455555....", "..5555555......." };
static const char *const REEDS[] = {
  "...5.....5...", "...5..3..5...", "...3..5..3...",
  ".1.3..5..3.1.", ".213..3.13.2.", "..23.13.232..",
  "1.23.23.233.1", ".233223233321", "..3443343443." };
static const char *const LEDGE[] = {
  "...........0000", ".........001111", "........0111222", ".......01223333",
  "......012333444", ".....0123444444", "....01234455555", "...012344544444",
  "..0123445444444", ".01234454444444", "012344544444444", "123445544444444" };
static const char *const ROCK[] = {
  "....333333....", "..332222235...", ".32222233435..",
  "3222333344445.", "3333444444455.", "44444455555555" };
static const char *const BLUFF[] = {
  "....555...55........55555....55.",
  "....5345..554445544533345....55.",
  "...53345..5433345553333445..5545",
  "...53345..5433355543334445..5345",
  "..533345.5543335454334455...5345",
  "..533445.5433345454334544..53345",
  "..53445..5433445.5444554...53345",
  "..5345...543345..544454...533445",
  ".53345...54345...54454....53445.",
  ".5345....53445...5455.....5345..",
  ".5345...53345....55......53345..",
  ".545....5345.....5.......5345...",
  ".55.....545..............545....",
  ".5......55...............55.....",
  "........5................5......" };
static const char *const FOAM[] = {
  "4444444444444aaabbbbb...", "4444444444445nnaaaaaa...",
  "444444444455nnaabbb.....", "4444444555nabb..........",
  "4444555nnnaaaaa.........", "45555nnaaabb............",
  "5555nnnaabb.............", "555nnnnaaaaaaa..........",
  "55nnnaabbbb.............", "55nnnnnnnn..............",
  "5nnnnbbbbbbb............", "nnnbbb.................." };
static const char *const GRASS[] = { "..2.....1.", "..32.1.12.", "1.32.222..", ".212122.12", "..2333232." };

static const char *const CHOPPER[] = {
  ".........55...........", ".........35...........", "......555555555....555",
  ".....5yyyo5awaa5...5y5", "....5wyyyo5baaw5..5y55", "...5ya5yyyo5555555yo5.",
  "...5ab5yyyyyyyyyyoo55.", "..5bab5yyyyo5555555...", ".55555yyyyo5..........",
  ".5yyyyyyoo5...........", "..55555555............", "....5...5.............",
  "..555555555..........." };
static const char *const WATCH[] = {
  "....555....", "...5yyy5...", "..55ooo55..", ".5ywwwwwy5.", "5ywww5wwwy5",
  "5owww5wwwo5", "5owww55wwo5", "5owwwwwwwy5", ".5oywwwyo5.", "..55ooo55..", "....555...." };

enum {
  LOOP = 960, PX = 48, LAKE = 102, LOOKOUT = 790,
  HOMES = 5, TREES = 3, ROOF = TREES, TANK = 28, JETS = 16, LABELS = 8,
  WARNING = 52, SECOND_LAKE = 45 * PK_FPS, RESCUE = 80 * PK_FPS
};
static const int house[HOMES] = { 266, 378, 481, 722, 933 };

typedef struct {
  int age, spread, ash, steam, sway;
} Tree;

typedef struct {
  Tree site[TREES + 1];  // Fire walks up the row to the roof.
  int gone, rest, cheer;
} Grove;

typedef struct {
  float x, y, vx, vy;
  int age, run;
} Jet;

typedef struct {
  float x, y;
  int points, age, color;
} Label;

typedef struct {
  float x, y, vy, speed, pitch, wind, gust;
  int tick, tank, pump, scoop, valve, press, held, run, chain, lastRun, streak;
  int wait, lost, safe, pouring, grin, bump, slosh, lift, dry;
  int nextFire, nextWind, rescue, frost, clock;
  float heli;
  Grove wood[HOMES];
  Jet drops[JETS];
  Label labels[LABELS];
  int nextLabel;
} Valley;
static Valley g;

static int loop(int x) {
  x %= LOOP;
  return x < 0 ? x + LOOP : x;
}
static int distance(int x) {
  return loop(x - pk_round(g.x) + 90) - 90;
}
static int lake(int x) {
  x = loop(x);
  return x < 176 || (pk.frame >= SECOND_LAKE && x >= 504 && x < 630);
}
static int ground(int x) {
  x = loop(x);
  if (lake(x)) return LAKE;
  if (x >= 685 && x < 864) {
    int dx = (int)pk_absf(x - LOOKOUT);
    int rise = dx < 22 ? 23 : 23 - (dx - 22) / 3;
    return 97 - (rise > 0 ? rise : 0);
  }
  if (x >= 300 && x < 402) return 97 - (int)pk_clamp((51 - pk_absf(x - 351)) / 5, 0, 6);
  return 97;
}
static int siteX(int h, int i) {
  return house[h] - (i == ROOF ? 0 : 70 - 21 * i);
}
static int tall(int h, int i) {
  if (i == ROOF) return 19;
  return (h + i) % 3 == 1 ? 20 : 26;
}
static int height(int h, int i) {
  int ash = g.wood[h].site[i].ash;
  if (!ash) return tall(h, i);
  return ash > 450 ? 15 : ash > 220 ? 7 : 16;
}

static void popup(float x, float y, int points, int color) {
  // Successive rescues share a narrow strip behind the tail.
  if (points > 0) for (int k = 0; k < LABELS; k++) {
    Label *a = &g.labels[k];
    if (!a->age || a->points < 0) continue;
    float top = a->y - (50 - a->age) / 3;
    if (pk_absf(y - top) < 10) y = top + 11;
  }
  g.labels[g.nextLabel] = (Label){x, y, points, 50, color};
  g.nextLabel = (g.nextLabel + 1) % LABELS;
}

static void award(float x, float y, int points, int color) {
  pk_add(points);
  popup(x, y, points, color);
}

static int duration(int i, int heat) {
  return i == ROOF ? 520 - 18 * heat : 274 - 9 * heat;
}
static void light(int h, int i, int age) {
  Tree *t = &g.wood[h].site[i];
  int heat = (int)pk_minf(18, g.tick / 360);
  t->age = age;
  t->spread = duration(i, heat);
}

static void start(void) {
  g = (Valley){ .x = 82, .y = 83.25f, .vy = 0.96f, .speed = 1.03f, .tank = 6, .heli = -18,
                .nextFire = 128, .nextWind = 20 * PK_FPS, .rescue = RESCUE };
  light(0, 0, 126);
  light(0, 1, 15);
  light(1, 0, 1);
}

static int hot(int h) {
  for (int i = 0; i <= ROOF; i++) if (g.wood[h].site[i].age) return 1;
  return 0;
}
static void lightning(void) {
  // Even at the shortest burn time, allow the trip to the cabin at full
  // throttle plus a second for the player to react, climb and scoop.
  int choices[HOMES], n = 0;
  int heat = (int)pk_minf(18, (g.tick + 900) / 360);
  int first = g.tick < 900 ? 0 : pk_range(0, g.tick < 2700 ? 1 : 2);
  for (int h = 0; h < HOMES; h++) {
    Grove *v = &g.wood[h];
    int d = loop(house[h] - pk_round(g.x));
    if (v->gone || v->rest || hot(h) || d < 215 || d > LOOP - 55) continue;
    if (g.tick < 180 && h != 3) continue;
    int i = first;
    for (int k = first; k < TREES; k++) if (v->site[k].ash) i = k + 1;
    if (i == TREES) continue;
    int span = (TREES - i) * duration(i, heat) + duration(ROOF, heat);
    if (span < 60 + d / 1.90f) continue;
    choices[n++] = h * TREES + i;
  }
  if (!n) { g.nextFire = 28; return; }
  int choice = choices[pk_range(0, n - 1)], h = choice / TREES;
  first = choice % TREES;
  light(h, first, 1);
  if (first && g.tick > 1860 && !g.wood[h].site[first - 1].ash && pk_chance(0.58f))
    light(h, first - 1, 1);
  g.nextFire = (int)pk_maxf(72, 218 - 10 * (g.tick / 360)) + pk_range(0, 26);
}

static void loss(int h) {
  Grove *v = &g.wood[h];
  int d = distance(house[h]);
  v->gone = 1;
  g.lost++;
  g.safe = 120;
  g.wait = 4;
  g.bump = 16;
  for (int i = 0; i <= ROOF; i++) {
    Tree *t = &v->site[i];
    if (t->age && i != ROOF) t->ash = 1270;
    t->age = 0;
  }
  float x = g.x + pk_clamp(d, -22, 119);
  int y = d >= -22 && d <= 119 ? ground(house[h]) - 15 : 30;
  popup(x, y - 5, -1, RED);
  pk_burst(x, y, 20, 1.8f, ORANGE, LCD4);
  pk_buzz(PK_HEAVY);
  pk_sound(S_BOOM);
}

static void fires(void) {
  if (g.frost) { g.frost--; return; }
  if (g.safe) { g.safe--; return; }
  if (--g.nextFire <= 0) lightning();
  for (int h = 0; h < HOMES; h++) {
    Grove *v = &g.wood[h];
    for (int i = ROOF; i >= 0; i--) {
      Tree *t = &v->site[i];
      if (!t->age) continue;
      t->age++;
      if (i == ROOF) {
        if (t->age == t->spread - 180) pk_sound(S_HURT);
        if (t->age >= t->spread) { loss(h); return; }
      } else {
        Tree *next = &v->site[i + 1];
        if (t->age == t->spread && !next->age && !next->ash && !next->steam)
          light(h, i + 1, 1);
        if (t->age >= t->spread + 171) { t->age = 0; t->ash = 1270; }
      }
    }
  }
}

static void soak(int h, int i, Jet *j) {
  Grove *v = &g.wood[h];
  Tree *t = &v->site[i];
  int x = siteX(h, i), y = ground(x) - height(h, i) + 3;
  int save = i == ROOF && t->spread - t->age <= 230;
  t->age = 0;
  t->steam = 78;
  t->sway = 15;
  if (!hot(h)) { v->rest = 143; v->cheer = 108; }
  if (!g.chain || j->run != g.lastRun) g.streak = 0;
  g.lastRun = j->run;
  g.chain = 44;
  g.streak++;
  int points = 10 * g.streak + (save ? 90 : i == ROOF ? 35 : 0);
  float wx = g.x + distance(x);
  award(wx, y - 22, points, save || g.streak > 1 ? GOLD : CREAM);
  pk_burst(wx, y, 13, 1.55f, AQUA, CREAM);
  pk_puff(wx, y - 2, 6, CREAM);
  if (save) pk_burst(wx, y - 10, 12, 1.7f, GOLD, CREAM);
  g.wait = save ? 4 : 2;
  g.grin = 27;
  pk_buzz(save ? PK_HEAVY : PK_MEDIUM);
  pk_sound(save ? S_WIN : g.streak > 1 ? S_GEM : S_COIN);
}

// Draw the aiming beads and integrate real drops with the same arc.
static void fall(Jet *j) {
  j->x += j->vx;
  j->y += j->vy;
  j->vy += 0.128f;
  j->vx += (g.wind - j->vx) * 0.069f;
}
static Jet release(float x) {
  return (Jet){x + 1, g.y + 9, g.speed, 0.55f + g.vy * 0.35f, 1, g.run};
}

static void water(void) {
  for (int k = 0; k < JETS; k++) {
    Jet *j = &g.drops[k];
    if (!j->age) continue;
    j->age++;
    fall(j);
    int x = pk_round(j->x), y = pk_round(j->y);
    int hit = 0, surface = ground(x);
    for (int h = 0; h < HOMES; h++) for (int i = 0; i <= ROOF; i++) {
      Tree *t = &g.wood[h].site[i];
      int sx = siteX(h, i);
      if (!t->age || pk_absf(loop(x - sx + LOOP / 2) - LOOP / 2) > 16) continue;
      if (y >= ground(sx) - height(h, i) - 1) { soak(h, i, j); hit = 1; }
    }
    if (hit || y >= surface || j->age > 44) {
      if (j->age > 3) pk_burst(j->x, j->y, 4, 1.1f, BLUE, AQUA);
      j->age = 0;
    }
  }
}
static void pour(void) {
  if (g.valve) g.valve--;
  if (!g.press || g.valve || !g.tank) return;
  if (!g.pouring) {
    pk_buzz(PK_LIGHT);
    pk_sound(S_SPLASH);
    g.run++;
  }
  g.pouring = 6;
  g.valve = 3;
  g.press = 0;
  g.tank--;
  for (int k = 0; k < JETS; k++) {
    if (g.drops[k].age) continue;
    g.drops[k] = release(g.x);
    break;
  }
}

static void pump(void) {
  if (g.tank >= TANK || ++g.pump % 3 == 0) return;
  if (++g.tank == TANK) {
    g.grin = 32;
    pk_sound(S_POWER);
    pk_buzz(PK_MEDIUM);
    pk_burst(g.x - 5, LAKE, 12, 1.5f, CREAM, AQUA);
  }
}
static void skim(void) {
  if (!g.scoop) {
    pk_buzz(PK_LIGHT);
    pk_sound(S_SPLASH);
    g.slosh = 14;
  }
  g.scoop = 5;
  if (g.tick % 2 == 0) pk_burst(g.x - 9, LAKE - 2, 3, 1.36f, AQUA, CREAM);
  pump();
}

static void flight(const PkPad *p) {
  float tilt = pk_clamp((pk_absf(p->pitch) - 0.062f) / 0.59f, 0, 1);
  g.pitch += ((p->pitch < 0 ? -tilt : tilt) - g.pitch) * 0.33f;
  float mass = (float)g.tank / TANK;
  float cruise = 1.01f + 1.06f * pk_clamp(p->throttle / 0.7f, 0, 1);
  g.speed += (cruise - mass * 0.13f - g.speed) * 0.076f;
  g.x += g.speed;
  int x = pk_round(g.x);
  float climb = g.pitch > 0 ? 1.74f - mass * 0.46f : 1.62f;
  g.vy += (-g.pitch * climb + 0.047f * mass - g.vy) * (0.21f - mass * 0.069f);
  if (g.lift) {
    g.lift--;
    g.vy = pk_minf(g.vy, -0.15f * g.lift);
  }
  g.y += g.vy;
  if (g.y < 27) { g.y = 27; g.vy = pk_maxf(0, g.vy); }

  // Read the slope ahead of the nose so even a full dive can clear the bank.
  float limit = lake(x) ? LAKE - 10 : ground(x) - 10;
  int twig = -1, top = 0, dx = 0;
  for (int h = 0; h < HOMES; h++) for (int i = 0; i <= ROOF; i++) {
    int sx = siteX(h, i), d = distance(sx);
    if (d < -16 || d > 55 || (i == ROOF && g.wood[h].gone)) continue;
    int y = ground(sx) - height(h, i);
    float clearance = y - 9 + pk_maxf(0, d - 12) * 0.89f;
    limit = pk_minf(limit, clearance);
    if (i < ROOF && d >= -2 && d <= 14 && g.y >= y - 11 && !g.bump) {
      twig = h * TREES + i;
      top = y;
      dx = d;
    }
  }
  int tower = distance(LOOKOUT);
  if (tower >= -22 && tower < 82)
    limit = pk_minf(limit, ground(LOOKOUT) - 47 + pk_maxf(0, tower - 18) * 0.85f);
  if (g.y >= limit) {
    g.vy = pk_minf(g.vy, pk_maxf(-1.7f, limit - g.y));
    g.y = limit;
  }
  if (twig >= 0) {
    Tree *t = &g.wood[twig / TREES].site[twig % TREES];
    t->sway = 24;
    g.bump = 21;
    g.wait = 2;
    g.lift = 10;
    g.vy = -1.5f;
    pk_burst(g.x + dx, top, 8, 1.35f, t->ash > 450 ? LCD5 : LEAF, LCD3);
    pk_sound(S_BOUNCE);
    pk_buzz(PK_LIGHT);
    // A brush with the canopy pays only with a deliberate dip.
    if (g.pitch < -0.12f && !t->ash) award(g.x + dx, top - 5, 3, GOLD);
  }
  // Let the scoop finish filling for five ticks as the hull clears the
  // lake, but allow a buffered release to open the doors immediately.
  if (lake(x) && g.y >= LAKE - 17) {
    if (g.pitch <= 0.06f) g.vy += (LAKE - 10 - g.y) * 0.025f;
    skim();
  } else if (g.press) g.scoop = 0;
  else if (g.scoop) {
    g.scoop--;
    pump();
  }
}

static int heliY(void) {
  return 31 + pk_round(3 * pk_sin(g.tick * 0.066f));
}
static void weather(void) {
  if (pk.frame >= g.nextWind) {
    g.gust = (pk_chance(0.5f) ? 1 : -1) * (0.65f + pk_unit() * pk_minf(1.24f, g.tick * 0.00022f));
    g.nextWind = pk.frame + pk_range(290, 440);
    pk_sound(S_WHOOSH);
  }
  g.wind = pk_toward(g.wind, g.gust, 0.018f);
  if (pk.frame >= g.rescue) {
    g.clock = 1;
    g.heli = PK_W + 17;
    g.rescue += 17 * PK_FPS;
    pk_sound(S_SELECT);
  }
  if (g.heli > -18) {
    g.heli -= 1.24f;
    if (g.clock && pk_absf(g.heli - PX) < 23 && pk_absf(heliY() + 18 - g.y) < 16) {
      g.frost = 5 * PK_FPS;
      pk_burst(g.x, g.y, 18, 1.7f, GOLD, CREAM);
      g.clock = 0;
      g.grin = 38;
      popup(g.x, g.y - 15, 5, AQUA);
      g.wait = 3;
      pk_sound(S_POWER);
      pk_buzz(PK_MEDIUM);
    }
  }
}

static void step(const PkPad *p) {
  if ((p->keys | p->pressed) & PK_A) g.press = 6;
  if (pk.frame == SECOND_LAKE) pk_sound(S_SPLASH);
  if (g.wait) { g.wait--; return; }
  g.held = (p->keys & PK_A) ? g.held + 1 : 0;
  g.tick++;
  pk_bits_step();
  if (g.bump) g.bump--;
  if (g.slosh) g.slosh--;
  if (g.grin) g.grin--;
  if (g.pouring) g.pouring--;
  if (g.chain) g.chain--;
  if (g.dry) g.dry--;
  for (int k = 0; k < LABELS; k++) if (g.labels[k].age) g.labels[k].age--;
  for (int h = 0; h < HOMES; h++) {
    Grove *v = &g.wood[h];
    if (v->rest) v->rest--;
    if (v->cheer) v->cheer--;
    for (int i = 0; i <= ROOF; i++) {
      Tree *t = &v->site[i];
      if (t->steam) t->steam--;
      if (t->sway) t->sway--;
      if (t->ash) t->ash--;
    }
  }
  if (g.lost == 3) {
    // Give the last collapse half a second before the result covers it.
    if (--g.safe <= 90) pk_over();
    return;
  }
  weather();
  flight(p);
  water();
  if ((p->pressed & PK_A) && !g.tank && !g.scoop) { g.dry = 26; pk_sound(S_TICK); }
  if (!g.scoop) pour();
  if (g.press) g.press--;
  fires();
}

// The pilot judges the lead by altitude, with a little variation from pass
// to pass. It can only aim at smoke already in view.
static void bot(PkPad *p) {
  int x = loop(pk_round(g.x));
  int fill = (x >= LOOP - 46 || x < 143) ||
             (pk.frame >= SECOND_LAKE && x >= 468 && x < 607);
  float cruise = 46 + 12 * pk_sin(g.tick * 0.024f) + 4 * pk_sin(g.tick * 0.065f);
  float aim = fill && g.tank < TANK ? 96 : cruise;
  if (g.clock && g.heli > PX - 5 && g.heli < 133) aim = heliY() + 17;
  if (x > 732 && x < 812) aim = 32;
  p->pitch = pk_clamp((g.y + 4 * g.vy - aim) * 0.059f, -0.61f, 0.59f);
  p->throttle = fill && g.tank < TANK ? 0.15f :
    (0.38f + pk_minf(0.16f, g.tick / 37000.0f) + 0.085f * pk_sin(g.tick * 0.018f));

  // A thumb tends to hold through the plume and reacts a few frames late.
  if (!g.tank || g.scoop) return;
  if (g.held && g.held < 16) p->keys = PK_A;
  int reaction = g.tick % 7;
  for (int h = 0; h < HOMES; h++) for (int i = 0; i <= ROOF; i++) {
    int sx = siteX(h, i), d = distance(sx);
    if (!g.wood[h].site[i].age || d < -5 || d > PK_W - PX) continue;
    float gap = pk_maxf(0, ground(sx) - tall(h, i) - g.y - 6);
    float lead = g.speed * (4 + gap * 0.35f) + g.wind * 2;
    float error = 6 * pk_sin(g.tick * 0.041f + i);
    float seen = d + reaction * g.speed;
    if (seen < lead + 12 + error && seen >= lead - 14 + error) p->keys = PK_A;
  }
}

// The two ridges slide past at different speeds. Each named point is a
// change in the outline, including the little saddles between the peaks.
typedef struct { int x, y; } Point;
static const Point ALPS[] = {
  {0,77}, {31,54}, {44,64}, {63,58}, {83,57}, {101,66},
  {109,62}, {147,79}, {169,61}, {181,69}, {217,62}, {233,59},
  {259,72}, {283,60}, {320,77}
};
static const Point HILLS[] = {
  {0,66}, {27,69}, {47,76}, {72,81}, {95,76}, {116,75}, {151,62},
  {178,68}, {193,76}, {223,80}, {260,71}, {276,73}, {305,64}, {320,66}
};
// Raise the scenery on the shelf to keep the lake clear of the title.
static int pan(void) {
  return pk.demo ? pk_round(pk_clamp((g.y - 27) * 0.47f, 0, 13)) : 0;
}

static const char *const CAP[] = {
  ".............................000......................................",
  "...........................000011.....................................",
  "..........................00000111....................................",
  ".........................0000011111...................................",
  ".......................0000000111111..00..............................",
  "......................00000001111111000111............................",
  ".....................0000000011111111011111...........................",
  "....................000000010111111011111111..........................",
  "..................000000011001112110111121111.........................",
  ".................00000011100111222111112211111........................",
  "................0000011111011112221112222121111.......................",
  "...............000011111100111222221122222221111......................",
  "..............00011111110111122222221222222222111.....................",
  ".............00111111111111122222222222222222222111...................",
  "...........00011111111111111222222222222222222222211..................",
  "..........00111111111111112222222221222222222222222211................",
  ".........01111111111011112222222221112222222222222222111..............",
  ".......011111111111011112222222221111122222221222222222211............",
  "......11111111111001111112222211111111112222221122222222211...........",
  "....111111111111011111112222111111111111122222211112222222211.........",
  "..111111111111111111111222111111111111111112222221111222222211........",
  "1111111111111111111111111111111111111111111111222221111112222211......",
  "111111111111111111111111111111111111111111111111122221111111122111....",
  "11111111111111111111111111111111111111111111111111111111111111111111..",
  "1111111111111111111111111111111111111111111111111111111111111111111111" };

static void ridge(const Point *pt, int n, int scroll, int near) {
  int lift = pan() * (near ? 2 : 1) / 3;
  for (int base = -(scroll % 320); base < PK_W; base += 320) {
    for (int i = 0; i + 1 < n; i++) {
      Point a = pt[i], b = pt[i + 1];
      for (int j = a.x; j < b.x; j += 2) {
        int x = base + j;
        if (x < -1 || x >= PK_W) continue;
        int y = a.y + (b.y - a.y) * (j - a.x) / (b.x - a.x) - lift;
        int w = j + 1 == b.x ? 1 : 2;
        pk_box(x, y, w, 98 - y, near ? LCD2 : LCD1);
      }
    }
    if (!near) {
      pk_art(PK_ART(CAP), base + 39, 39 - lift, 0);
      pk_art(PK_ART(CAP), base + 188, 45 - lift, 0);
    }
  }
}

static void sky(void) {
  pk_clear(LCD1);
  int sun = 131 - pk_round(g.x * 0.017f) % 228;
  if (sun < -18) sun += 228;
  pk_disc(sun, 34, 12, LCD0);
  pk_disc(sun, 34, 10, CREAM);
  pk_box(sun - 12, 38, 25, 1, LCD0);
  pk_box(sun - 10, 41, 20, 2, LCD0);
  for (int i = 0; i < 4; i++) {
    int x = (i * 81 + 59 + 324 - pk_round(g.x * 0.105f + g.tick * 0.08f) % 324) % 324 - 46;
    int y = (int[]){23, 42, 27, 35}[i];
    pk_art(PK_ART(CLOUD), x, y, i % 2);
    pk_box(x - 6, y + 11, 18, 1, LCD0);
    pk_box(x + 31, y + 6, 21, 1, LCD0);
  }
  for (int i = 0; i < 3; i++) {
    int x = (154 + 364 - (g.tick / 2) % 364) % 364 - i * 10;
    int y = 27 + (i == 0 ? 3 : i == 1 ? -1 : 6) + pk_round(2 * pk_sin(g.tick * 0.034f));
    int flap = ((g.tick + 5 * i) / 10) % 3 - 1;
    pk_dot(x, y, LCD4);
    pk_line(x - 3, y + flap, x - 1, y - 1, LCD3);
    pk_line(x + 1, y - 1, x + 3, y + flap, LCD3);
  }
  int haze = 53 - pan() / 3;
  pk_box(0, haze, PK_W, 48, LCD0);
  for (int x = -(pk_round(g.x * 0.16f) % 93); x < PK_W; x += 93) {
    pk_box(x, haze - 1, 51, 1, LCD0);
    pk_box(x + 8, haze - 2, 19, 1, LCD0);
    pk_box(x + 18, haze - 5, 24, 1, LCD0);
    pk_box(x + 60, haze - 4, 11, 1, LCD0);
  }
  ridge(ALPS, sizeof ALPS / sizeof *ALPS, pk_round(g.x * 0.19f), 0);
  ridge(HILLS, sizeof HILLS / sizeof *HILLS, pk_round(g.x * 0.36f), 1);
  int line = 88 - pan();
  int step = pk_round(g.x * 0.51f);
  pk_box(0, line, PK_W, 18, LCD2);
  for (int x = -(step % 24); x < PK_W; x += 24) {
    int y = line - 10 + pk_round(2 * pk_sin((x + step) * 0.077f));
    pk_art(PK_ART(RIDGE), x, y, PK_FLASH(LCD3));
    pk_box(x, y + 9, 24, line - y - 6, LCD3);
    pk_box(x, line + 3, 16, 1, LCD2);
    pk_box(x + 5, line + 6, 9, 1, LCD1);
  }
  if (pk_absf(g.wind) > 0.2f) {
    int wind = pk_round(g.wind * 8);
    for (int i = 0; i < 3; i++) {
      int x = (int)(g.x * -0.32f + (g.wind > 0 ? 2 : -2) * g.tick + 80 * i) % 252;
      if (x < -20) x += 252;
      int y = 30 + i * 14;
      pk_box(x - 6, y, 13, 1, LCD0);
      pk_box(x + wind, y - 2, 5, 1, LCD0);
    }
  }
}

static void shore(int cam) {
  int line = LAKE - pan();
  for (int x = 0; x < PK_W; x++) {
    int u = loop(cam + x), y = ground(u) - pan();
    if (lake(u)) {
      pk_box(x, y, 1, PK_H - y, BLUE);
      pk_box(x, y, 1, 4, AQUA);
      pk_dot(x, y, CREAM);
      if ((u + g.tick / 4) % 15 < 7) pk_dot(x, y + 3, BLUE);
      if ((u + 33 - g.tick / 5 % 33) % 33 < 13) pk_dot(x, y + 7, AQUA);
      if ((u + 8 + g.tick / 5) % 23 < 7) pk_dot(x, y + 13, AQUA);
      if ((u + 37 - g.tick / 7 % 37) % 37 < 14) pk_dot(x, y + 18, NAVY);
      if ((u + 5 + g.tick / 6) % 27 < 14) pk_dot(x, y + 23, NAVY);
    } else {
      pk_box(x, y, 1, PK_H - y, LCD4);
      for (int j = 0; j < 8; j++) pk_dot(x, y + j, BANK[j][u % 24] - '0');
      int floor = 121 - pan() + pk_round(3 * pk_sin(u * 0.11f));
      pk_box(x, floor, 1, 28, LCD5);
    }
  }
  for (int x = -35; x < PK_W + 18; x++) {
    int u = loop(cam + x), y = ground(u) - pan();
    if (lake(u)) {
      if (u % 33 == 6) {
        int sy = y + 6 + (u % 4) * 4;
        int w = (g.tick / 8 + u) % 4;
        pk_box(x - w, sy, 1 + w * 2, 1, CREAM);
        if (w == 2) pk_box(x, sy - 2, 1, 5, CREAM);
      }
      if (u == 11 || u == 148 || u == 517) {
        pk_art(PK_ART(REEDS), x + 2, line, 0);
        pk_art(PK_ART(ROCK), x, line + 6, 0);
        pk_box(x - 3, line + 11, 20, 1, AQUA);
      }
      if (!lake(u - 1) || !lake(u + 1)) {
        int left = !lake(u - 1);
        int edge = left ? x - 1 : x - 13;
        for (int j = 0; j < 6; j++) pk_box(edge + (left ? 0 : j), line + 6 + j, 15 - j, 1, LCD4);
        pk_art(PK_ART(LEDGE), edge, line - 5, left ? PK_FLIP_X : 0);
        pk_art(PK_ART(GRASS), edge + 3, line - 5, 0);
        pk_art(PK_ART(ROCK), edge - 1, line + 6, left ? 0 : PK_FLIP_X);
        pk_box(edge - 3, line + 12, 18, 1, AQUA);
        pk_art(PK_ART(FOAM), left ? x - 5 : x - 18, line + 14, left ? 0 : PK_FLIP_X);
      }
    } else {
      if (u % 28 == 4) pk_art(PK_ART(GRASS), x, y - 4, g.tick / 30 % 2);
      if (!lake(u + 15)) {
        if (u % 53 == 13) pk_art(PK_ART(STONE), x, y + 10, 0);
        if (u % 53 == 36) {
          pk_box(x, y + 14, 5, 2, LCD3);
          pk_box(x + 5, y + 13, 2, 1, LCD3);
          pk_box(x + 1, y + 16, 6, 1, LCD5);
        }
        if (u % 19 == 11) pk_art(PK_ART(GRASS), x, 117 - pan(), PK_FLASH(LCD5));
        if (u % 47 == 5) pk_art(PK_ART(SPRUCE), x, 108 - pan(), PK_FLASH(LCD5));

        if (u >= 745 && u < 836 && u % 13 == 4)
          pk_art(PK_ART(FIR), x, 103 - pan() - u % 9, PK_FLASH(LCD5));
      }
    }
  }

  int cliff = PX + distance(LOOKOUT);
  if (cliff >= -54 && cliff < PK_W + 54) {
    // The cliff face follows the turf, with the ledge shaded under the rim.
    for (int j = -47; j < 49; j++) {
      int top = ground(LOOKOUT + j) + 6 - pan();
      if (cliff + j < 0 || cliff + j >= PK_W) continue;
      int col = (j + 47) % 32;
      if (j > 16) col = 31 - col;
      for (int k = 0; k < 15; k++) {
        char pixel = BLUFF[k][col];
        if (pixel != '.') pk_dot(cliff + j, top + k, pixel - '0');
      }
    }
  }

  // Before the spring floods, the second basin is a reed bed.
  if (pk.frame < SECOND_LAKE) {
    int x = PX + distance(504);
    for (int j = 0; j < 7; j++) {
      int xx = x + j * 17;
      if (xx < -15 || xx >= PK_W) continue;
      if (j % 2 == 0) pk_art(PK_ART(REEDS), xx, line - 13, j % 3 == 0);
      else pk_art(PK_ART(ROCK), xx, line - 10, 0);
    }
  }

  // Keep the shadow on one surface when crossing a shore.
  for (int j = -10; j <= 10; j++) {
    int u = cam + PX + j, y = ground(u) + 1 - pan();
    pk_box(PX + j, y, 1, pk_absf(j) < 7 ? 2 : 1, lake(u) ? NAVY : LCD4);
  }
}

static void blaze(int x, int y, int age, int roof) {
  int frame = g.tick + (loop(x + pk_round(g.x) - PX) / 3) % 44;
  int big = age > 153 || (roof && age > WARNING);
  int f = frame / 6;
  int flip = f % 2;
  int dy = (int)(pk_sin(frame * 0.23f) * 1.7f);
  for (int k = 0; k < 3; k++) {
    int t = (frame + k * 14) % 42;
    int dx = pk_round((g.wind * 0.34f - 0.13f) * t + 2 * pk_sin(t * 0.21f));
    if (t < 30) pk_art(PK_ART(SMOKE), x - 5 + dx, y - t - (big ? 13 : 5), k % 2);
    else pk_disc(x + dx, y - t - (big ? 10 : 2), (42 - t) / 4, LCD2);
  }
  if (age < WARNING) {
    pk_box(x - 2, y - 2, 4, 3, WINE);
    pk_box(x - 1, y - 3, 2, 3, ORANGE);
    pk_dot(x + 1, y - 3 - frame % 7, GOLD);
    return;
  }
  if (big) {
    pk_art(f % 4 < 2 ? PK_ART(FIRE) : PK_ART(FLAME_HIGH), x - 8, y - 16 + dy, flip);
    pk_art(PK_ART(SPARK), x - 9 + (f % 3), y - 6 - dy, flip);
    pk_art(PK_ART(SPARK), x + 3 + (f % 2), y - 5 + dy, !flip);
  } else if (age < WARNING + 28) pk_art(PK_ART(SPARK), x - 3, y - 7 + dy, flip);
  else pk_art(PK_ART(FLARE), x - 6, y - 12 + dy, flip);
  for (int k = 0; k < 3; k++) {
    int t = (frame + k * 8) % 23;
    int dx = pk_round(6 * pk_sin(t * 0.043f + k * 2.8f) + t * g.wind * 0.27f);
    pk_box(x + dx, y - 10 - t, 1, 2, k == 1 ? RED : GOLD);
  }
}

static void pine(int x, int y, int h, int i) {
  Tree t = g.wood[h].site[i];
  int lean = g.wind > 0.7f ? 1 : g.wind < -0.7f ? -1 : 0;
  if (t.sway) lean = pk_round(2 * pk_sin(t.sway * 0.44f));
  int ht = height(h, i);
  pk_box(x - 7, y, 15, 1, LCD3);
  pk_box(x - 4, y, 9, 1, LCD5);
  if (t.ash > 450) pk_art(PK_ART(SNAG), x - 6, y - ht, 0);
  else if (t.ash > 220) pk_art(PK_ART(SHOOT), x - 4, y - ht, 0);
  else {
    PkArt tree = ht == 26 ? PK_ART(FIR) : ht == 20 ? PK_ART(SPRUCE) : PK_ART(SAPLING);
    int w = pk_art_w(tree);
    int bend = lean + (g.tick / 52 + h + i) % 2;
    int cut = 8;
    pk_art((PkArt){tree.rows, cut}, x - w / 2 + bend, y - ht, 0);
    pk_art((PkArt){tree.rows + cut, tree.h - cut}, x - w / 2, y - ht + cut, 0);
  }
}

static void cabin(int h, int x, int y) {
  Grove *v = &g.wood[h];
  pk_box(x - 15, y, 31, 1, LCD4);
  if (v->gone) {
    pk_art((PkArt){LODGE + 13, 6}, x - 13, y - 6, PK_FLASH(LCD5));
    pk_box(x + 6, y - 12, 4, 10, LCD5);
    pk_box(x + 7, y - 11, 1, 8, LCD4);
    pk_art(PK_ART(ROCK), x - 10, y - 6, PK_FLASH(LCD4));
    return;
  }
  int porch = h == 1 || h == 3;
  pk_art(porch ? PK_ART(CHALET) : PK_ART(LODGE), x - 13, y - 19, 0);
  if ((g.tick / 41 + h) % 3 == 2) pk_box(x + 6, y - 7 - porch, 1, 2, CREAM);
  int up = (g.tick / 11) % 2, cheer = v->cheer > 0;
  int hop = cheer ? pk_round(6 * pk_absf(pk_sin(g.tick * 0.18f))) : 0;
  int py = y - 10 - hop;
  pk_box(x + 12, y, 9, 1, LCD4);
  pk_art(PK_ART(PERSON), x + 12, py, PK_FLIP_X);
  if (up || cheer) {
    pk_box(x + 12, py + 5, 2, 2, LCD5);
    pk_dot(x + 12, py + 5, SKIN);
    pk_box(x + 19, py + 3, 2, 4, LCD5);
    pk_dot(x + 20, py + 3, SKIN);
  }
  if (cheer) pk_heart(x + 13, py - 9, 1);
  else if (v->site[ROOF].age && up) pk_sign(x + 14, py - 9, '!', WINE);
}

static void village(void) {
  int x = PX + distance(LOOKOUT), y = ground(LOOKOUT) - pan();
  if (x > -22 && x < PK_W + 22) {
    pk_art(PK_ART(TOWER), x - 9, y - 33, 0);
    int dir = g.wind > 0 ? 1 : -1;
    pk_box(x, y - 40, 1, 9, LCD5);
    for (int i = 1; i < 11; i++) {
      int off = pk_round(1.2f * pk_sin((g.tick - i * 3) * 0.13f)) + (g.wind ? 0 : i / 3);
      pk_box(x + i * dir, y - 40 + off, 1, i > 6 ? 2 : 3, i / 3 % 2 ? CREAM : GOLD);
    }
  }
  for (int h = 0; h < HOMES; h++) {
    for (int i = 0; i <= ROOF; i++) {
      int u = siteX(h, i);
      x = PX + distance(u);
      if (x < -24 || x >= PK_W + 24) continue;
      y = ground(u) - pan();
      if (i == ROOF) cabin(h, x, y);
      else pine(x, y, h, i);
      Tree t = g.wood[h].site[i];
      int crown = y - height(h, i) + 8;
      if (t.age) blaze(x, crown, t.age, i == ROOF);
      if (t.steam > 68)
        pk_art(PK_ART(SPLASH), x - 11, crown - 14 - (78 - t.steam) / 2, 0);
      if (t.steam > 30) for (int k = 0; k < 3; k++) {
        int rise = (78 - t.steam) - k * 8;
        if (rise > 0 && rise < 30)
          pk_art(PK_ART(STEAM), x - 9 + k * 5, crown - rise - 2, k % 2);
      }
    }
  }
}

static void delivery(void) {
  if (g.heli <= -18) return;
  int x = pk_round(g.heli), y = heliY() - pan() / 2;
  int bob = pk_round(2 * pk_sin(g.tick * 0.14f));
  if (g.clock) pk_line(x, y, x + bob, y + 17, LCD5);
  pk_art(PK_ART(CHOPPER), x - 11, y - 6, 0);
  if (g.clock) pk_art(PK_ART(WATCH), x - 5 + bob, y + 13, 0);
  int r = g.tick / 3 % 2 ? 12 : 5;
  pk_box(x - r - 2, y - 7, r * 2 + 1, 1, LCD5);
  pk_box(x - r - 2, y - 7, 3, 1, CREAM);
}

static void stream(int cam) {
  if (g.tank && !g.scoop && !g.pouring && g.y < 69) {
    // Only mark the first half of the arc. Keep the target in plain sight.
    Jet j = release(PX);
    for (int i = 0; i < 17; i++) {
      if (i % 5 == 4 && j.y < 77) {
        int x = pk_round(j.x), y = pk_round(j.y) - pan();
        pk_box(x - 1, y, 3, 2, NAVY);
        pk_dot(x, y, CREAM);
      }
      fall(&j);
    }
  }
  for (int k = 0; k < JETS; k++) {
    Jet j = g.drops[k];
    if (!j.age) continue;
    int x = pk_round(j.x) - cam, y = pk_round(j.y) - pan();
    pk_art(PK_ART(POUR), x - 4, y - 3, k % 2);
    if (j.age > 5) {
      pk_box(x - 3, y - 6, 1, 2, AQUA);
      pk_box(x + 3, y - 5, 1, 2, CREAM);
    }
  }
}

static void plane(void) {
  int x = PX, y = pk_round(pk_maxf(21, g.y + 0.81f * pk_sin(g.tick * 0.105f) - pan()));
  if (g.scoop) {
    pk_art(PK_ART(WAKE), x - 34, LAKE - pan() - 8 + (g.tick / 3 % 2), 0);
    pk_box(x - 34, LAKE - pan() + 3, 35, 1, CREAM);
  }
  int pose = g.vy > 0.71f ? 1 : g.vy < -0.67f ? -1 : 0;
  if (g.scoop) pose = 0;
  int squash = g.slosh > 9 || g.bump > 16;
  int head = y - 10 + pose * 2 + squash;
  PkArt boat = pose < 0 ? PK_ART(CLIMB) : pose ? PK_ART(DIVE) : PK_ART(BOAT);
  pk_art(boat, x - 18, head - (pose > 0 ? 3 : 0), 0);
  if (g.bump || g.grin || (g.tick + 54) % 183 < 6) {
    PkArt eye = g.bump ? PK_ART(WINCE) : g.grin ? PK_ART(GRIN) : PK_ART(BLINK);
    pk_art(eye, x + 5, head + 4, 0);
  }

  // The painted tank has its own moving waterline.
  if (!pose) {
    int level = (g.tank * 3 + TANK - 1) / TANK;
    pk_box(x - 4, head + 16, 10, 3 - level, LCD2);
    if (level) {
      pk_box(x - 4, head + 19 - level, 10, 1, AQUA);
      pk_box(x + (g.tick / 8) % 4, head + 19 - level, 2, 1, CREAM);
    }
  }
  if (pose > 0 || squash) pk_art(PK_ART(WING_UP), x - 13, y - 1, 0);
  else if (pose < 0) pk_art(PK_ART(WING_DOWN), x - 13, y + 1, 0);
  else pk_art(PK_ART(WING), x - 13, y, 0);
  if (g.pouring) {
    pk_box(x - 4, y + 8, 2, 3, LCD5);
    pk_box(x + 4, y + 8, 2, 3, LCD5);
    pk_box(x - 2, y + 8, 6, 2, AQUA);
  }
  int f = g.tick / 2 % 4;
  int py = head + 11;
  if (f == 0) pk_art(PK_ART(BLADE), x + 16, py - 8, 0);
  else if (f != 2) pk_art(PK_ART(SPIN), x + 16, py - 5, f == 1 ? 0 : PK_FLIP_X);
  else {
    pk_box(x + 17, py - 4, 2, 9, LCD5);
    pk_box(x + 17, py - 4, 1, 1, GOLD);
    pk_box(x + 17, py + 4, 1, 1, GOLD);
  }
  pk_art(PK_ART(HUB), x + 15, py - 2, 0);
}

static void scores(int cam) {
  for (int k = 0; k < LABELS; k++) {
    Label a = g.labels[k];
    if (!a.age) continue;
    int x = pk_round(a.x) - cam, y = pk_round(a.y) - (50 - a.age) / 3 - pan();
    int pts = a.points > 0 ? a.points : -a.points;
    if (a.points < 0) { x = 17; y = 24 - (50 - a.age) / 5; }
    int w = pts >= 100 ? 25 : pts >= 10 ? 19 : 13;
    // Numbers rise in the wake, clear of the wing and the upcoming fire.
    if (a.points > 0) x = (int)pk_clamp(x, w / 2 + 2, PX - 21 - w / 2);
    x -= w / 2;
    y = (int)pk_maxf(12, y);
    pk_box(x, y - 1, w, 9, LCD5);
    pk_sign(x + 1, y, a.points > 0 ? '+' : '-', a.color);
    pk_num(x + 7, y, pts, a.color);
  }
}

static void instruments(void) {
  int next = LOOP;
  for (int h = 0; h < HOMES; h++) {
    for (int i = 0; i <= ROOF; i++) {
      if (!g.wood[h].site[i].age) continue;
      int d = loop(siteX(h, i) - pk_round(g.x) + 5) - 5;
      if (d < next) next = d;
    }
  }
  // A bobbing droplet over the inlet marks the low pass when nearly dry.
  if (g.tank < TANK / 2 && !g.scoop) {
    for (int i = 0; i <= (pk.frame >= SECOND_LAKE); i++) {
      int x = PX + distance(i ? 549 : 77);
      if (x < PX + 14 || x >= PK_W - 5) continue;
      int y = LAKE - pan() - 22 + pk_round(2 * pk_sin(g.tick * 0.127f));
      pk_art(PK_ART(DROP), x - 3, y, 0);
      for (int k = 0; k < 3; k++) pk_box(x - 2 + k, y + 10 + k, 5 - k * 2, 1, NAVY);
    }
  }
  if (next < LOOP) {
    int x = (int)pk_minf(PK_W - 8, PX + next);
    int y = PK_HUD + (g.tick / 14) % 2;
    int overWing = next < 22 && g.y - pan() < 35;
    if (!overWing) pk_art(PK_ART(SPARK), x - 3, y, 0);
    for (int i = 0; i < 3; i++) {
      if (PX + next > PK_W - 6) pk_box(x + 4 + i, y + 1 + i, 1, 5 - i * 2, LCD5);
      else pk_box(x - 2 + i, y + (overWing ? 0 : 9) + i, 5 - i * 2, 1, overWing ? WINE : LCD5);
    }
  }

  pk_hud(3 - g.lost, 3, -1);
  pk_art(PK_ART(DROP), 31, 1, 0);
  pk_box(40, 1, 53, 8, LCD5);
  int fill = (g.tank * 49 + TANK - 1) / TANK;
  pk_box(42, 3, 49, 4, g.dry ? NAVY : LCD3);
  pk_box(42, 3, fill, 4, BLUE);
  pk_box(42, 3, fill, 1, AQUA);
  for (int i = 1; i < 5; i++) pk_box(41 + i * 10, 3, 1, 4, LCD5);
  if (g.scoop && fill == 49) pk_box(42, 3, fill, 1, CREAM);

  for (int h = 0; h < HOMES; h++) {
    int x = 100 + h * 8;
    Grove *v = &g.wood[h];
    Tree t = v->site[ROOF];
    if (v->gone) { pk_box(x, 7, 5, 1, LCD3); continue; }
    if (t.age) {
      int time = t.spread - t.age;
      pk_box(x - 1, 1, 7, 9, time > 180 || g.tick / 16 % 2 ? WINE : RED);
      pk_num(x, 2, (time + 59) / 60, CREAM);
    } else if (hot(h)) {
      pk_art(PK_ART(SPARK), x - 1, 1, (g.tick / 17) % 2);
    } else {
      pk_box(x, 4, 5, 4, LCD4);
      pk_box(x + 1, 3, 3, 1, LCD4);
      pk_dot(x + 2, 2, LCD4);
      pk_box(x + 2, 6, 1, 2, LCD1);
    }
  }
  int current = 0, position = loop(pk_round(g.x));
  while (current < HOMES && position > house[current]) current++;
  pk_box(101 + 8 * (current % HOMES), 9, 3, 1, GOLD);
  if (g.frost) {
    pk_art(PK_ART(WATCH), 143, -1, 0);
    pk_num(156, 2, (g.frost + 59) / 60, NAVY);
  } else if (pk_absf(g.wind) > 0.16f) {
    int f = g.wind > 0 ? 1 : -1;
    int end = 152 + f * 7;
    pk_box(146, 5, 13, 1, LCD5);
    pk_line(end - f * 3, 2, end, 5, LCD5);
    pk_line(end - f * 3, 8, end, 5, LCD5);
    pk_box(150, 3, 4, 1, LCD4);
  }
}

static void draw(void) {
  int cam = pk_round(g.x) - PX;
  sky();
  shore(cam);
  village();
  delivery();
  stream(cam);
  pk_bits_draw(cam, pan());
  plane();
  scores(cam);
  instruments();
}

const PkGame pk_water_bomber = {
  "water-bomber", "WATER BOMBER", "Fill up on the lakes, hold WATER over fires.", PK_FLIGHT,
  .right = { PK_A, "WATER", "fire" },
  .start = start, .step = step, .draw = draw, .bot = bot
};
