// ACE PATROL. The lever buys more points at the price of less time between targets.
#include "../pocket.h"

// The wings tuck in as the pilot banks. The prop, scarf and cockpit move independently.
static const char *const WINGS[] = {
  ".....55.............55.....",
  ".....55.............55.....",
  "..55555555555555555555555..",
  ".5awwwwwwwwwwwwwwwwwwwwwa5.",
  "5abwyyyyyyyyyyyyyyyyyyywba5",
  "5bbwyyoyyyyyyyyyyyyyoyywbb5",
  "5nn0yoooooo55555oooooooynn5",
  ".55ookkk555.....555kkkoo55.",
  "...55555...........55555..." };
static const char *const BANK[] = {
  "......55................",
  "...55555555.............",
  "..5awwwwwww55.....55....",
  ".5abwyyyyyyww55...55....",
  "5abbyyyyyyyyyww5555555..",
  "5nbwyyoyyyyyyyyywwwywb5.",
  "5nn0yoooyyyy555yyyyywb5.",
  ".55ookkk5555...5oooywn5.",
  "...55555........55okn5..",
  "..................555..." };
static const char *const FUSE[] = {
  ".....55555.....",
  "....5wwyyo5....",
  "...5wwyyyyo5...",
  "...5wyooooo5...",
  "...5y5555555...",
  "...55waabbn5...",
  "...5waabbbn5...",
  "...5abnnnbn5...",
  "...5n5wnw5n5...",
  "...55nana5n5...",
  "....5555555....",
  "....5wyyy05....",
  ".....5yyo5.....",
  "..5555yyo5555..",
  ".5bawwyyowwab5.",
  "5nbwyoyyokywbn5",
  ".555555o555555.",
  "......555......" };
static const char *const CRUMPLED[] = {
  "......555......",
  "....55wyw55....",
  "...5wwyyoyy5...",
  "..5yo555555o5..",
  "..555wbaaan55..",
  "..5abn5bb5bn5..",
  "..5nn5n55n5n5..",
  "...555555555...",
  "....5wyoyo5....",
  "..555yoyoy555..",
  ".5bawwyoywwab5.",
  "5nbwoooyooowbn5",
  ".555555o555555.",
  "......555......" };
static const char *const SCARF_A[] = {
  "........5555", "......55rrd5", ".....5rrrd5.", "..555rrd55..", "55rrrdd5....", "5rrd555.....", ".555........" };
static const char *const SCARF_B[] = {
  ".....5555", "....5rrd5", "....5rd5.", "...5rrd5.", ".55rrd5..", "5rrdd5...", "5rd55....", "55......." };
static const char *const PROP_A[] = { ".55555..555..", "500ww555ww225", ".55555y55555.", "......5......" };
static const char *const PROP_B[] = { "..5555.......", "..5w0555.....", "...555y5555..", "......550055." };
static const char *const PROP_C[] = { ".......5555..", ".....5550w5..", "..5555y555...", ".550055......" };
static const char *const DART[] = {
  "55.............55",
  "5w555..555..555w5",
  "5rw0w55ww055w0rd5",
  ".5rr0ww5w5w0rrd5.",
  "..5rr0w5w500rd5..",
  "..5wrw05w501w05..",
  "...5ww05w51105...",
  "....5w05w5105....",
  ".....505w515.....",
  ".....555w555.....",
  "......5rrd5......",
  ".......5d5.......",
  "........5........" };
static const char *const BALLOON[] = {
  ".....5555555.....",
  "...55wswwssr55...",
  "..5wwrrwwyrrrd5..",
  ".5wwrrwwwwrrrrd5.",
  ".5wsrrwwwwrrrrd5.",
  "5wsrrrwww00rrrdd5",
  "5srrrdww000drrdd5",
  "5rrrrdddddddrrdd5",
  "5rdd5ww555ww5ddd5",
  ".5dd50w555w05dd5.",
  ".5ddd5555555ddd5.",
  "..5rrdw000drrd5..",
  "...5rd0000drd5...",
  "....55dddd555....",
  ".....5555555.....",
  ".....5.....5.....",
  ".....5.....5.....",
  "....555555555....",
  "....5wyyyyyo5....",
  ".....5okkkk5.....",
  ".....5555555....." };
static const char *const BOAT[] = {
  "..55555555555..",
  ".5w00000000015.",
  ".5011111111125.",
  ".5055555555515.",
  ".55wwwwwwww055.",
  "5w5wnaanaann515",
  "5050nnnnnnnn515",
  "505555555555525",
  "5w0rrrrrrrrr125",
  "502dd55555dd125",
  ".5w35wrrrd5325.",
  ".5015rrrdd5125.",
  "..50155d55125..",
  "..5w025552105..",
  "...5w0555105...",
  "....5r555d5....",
  ".....5rrd5.....",
  "......555......" };
static const char *const TANK[] = {
  ".55555.....55555.",
  "5w010555555501025",
  "5n3n5wwwww015n3n5",
  "50105033333250105",
  "5n3n555555555n3n5",
  "50105wwrrrrd50105",
  "5n35wrrrdddd55nn5",
  "5015rr55555rd5015",
  "5n35ddrrrrrdd53n5",
  "501055ddddd550105",
  "5n3n5rr555rd5n3n5",
  "50105555555550105",
  ".5555.......5555." };
static const char *const SHELL[] = {
  "..555..", ".5rrr5.", "5rwwwr5", "5rwwwo5", "5owwyo5", ".5ooo5.", "..555.." };
static const char *const SHOT[] = { ".n.", "nwn", "nwn", "nan", ".b.", ".a." };
static const char *const STAR[] = {
  "......5......",
  ".....5w5.....",
  ".....5w5.....",
  "....5wwy5....",
  ".5555wyy5555.",
  "5wwwyyyyyyyo5",
  ".5wyyyyyyyo5.",
  "..5yyyyyyo5..",
  "...5yyyyo5...",
  "..5yyyoyoo5..",
  "..5yo555yo5..",
  "..5o5...5o5..",
  "..55.....55.." };
static const char *const BOMB[] = {
  "....55y", "..55.o.", ".5nn5..", "5wann5.", "5bn555.", "5nn555.", ".5555.." };
static const char *const BADGE[] = {
  "...5...", "..5y5..", "55wy555", "5yyyyy5", ".5yoy5.", ".5o5o5.", ".55.55." };
static const char *const POINT[] = { "5555555", "5wrrrd5", ".5rrd5.", "..5d5..", "...5..." };
static const char *const POP[] = {
  "....oo....o....", "....oyo..oy....", ".o..owyoywo....", ".oyoywwwyyo.oo.",
  "..owwwwwwwwyo..", "..oywwwwwwyo...", ".oywwwwwwwwyo..", "oyywwwwwwwwyyo.",
  "..oywwwwwwyo...", "...oywwwyyoyyo.", "..oyyoyyo...oo.", "..oo..oyo......",
  ".......o......." };
static const char *const RING[] = {
  "........oo....o....", "....oyoo..o.oy.....", "...oywy....owyo....", "..oyw......oywyo...",
  "..yw.........oy....", ".oy............wo..", ".y.............oyo.", "oy..............yo.",
  "oy...............o.", "..o.............o..", "..yo...........yo..", "..oyo.........oy...",
  "...oyo....o..oyy...", "....oo...oyo..o....", ".......oyyo........", "........oo........." };
static const char *const MINI[10][5] = {
  {"555","5.5","5.5","5.5","555"}, {".5.","55.",".5.",".5.","555"},
  {"555","..5","555","5..","555"}, {"555","..5",".55","..5","555"},
  {"5.5","5.5","555","..5","..5"}, {"555","5..","555","..5","555"},
  {"555","5..","555","5.5","555"}, {"555","..5",".5.",".5.",".5."},
  {"555","5.5","555","5.5","555"}, {"555","5.5","555","..5","555"} };

// A ribbed gas bag and two detachable engine cars.
static const char *const AIRSHIP[] = {
  "......55555................55555555555555555............",
  ".....5wssrd55.........55555wwwwwwwwwwwwwwww05555........",
  ".....5wrrrdrd55...5555wwww0000000000000000000ww0555.....",
  "....5wrrddd5rrd555www00wwr000000w10000000w100000w0055...",
  "....5wrd55555wwww000001wrr00000w100000000w100000rr0w05..",
  "...55555www00000000011wrrr00000w100000000w10000rrr00w05.",
  "..5wwwww00000001111111wrrd111110211111111021111rrd11105.",
  ".5ww0111111110111111110rrd111110211111111055555rrd111125",
  "50111111111102111111110rrd1111102111111115rrrdd555511125",
  "55555555551102111111110rrd11111021111111155ddr555ww51125",
  "5wrrrdddd55555222222221rrd222221322222222555555wwww52225",
  ".5555555552223222222221ddd222221322222222255555000552225",
  "...52222222222333333332ddd33333333333333333335555533325.",
  "....5533333333333333332ddd333333333333333333333dd33335..",
  ".....5d5555333333333333ddd333333333333333333333dd3355...",
  ".....5rrdd55555nnnnnnnnndnnnnnnnnnnnnnnnnnnnnnn5555.....",
  "....5rrddd55...55555555555555555555555555555555.........",
  "....555555.........55.....5w000000105.....55............",
  ".........................5nanaananan5...................",
  ".........................5nnnnnnnnnn5...................",
  "..........................5555555555...................." };
static const char *const ENGINE[] = {
  "...555555555...", "..5wrrrrrrrd5..", ".5wrrdddddrdd5.", ".5rr5w03035rd5.",
  ".5rd5030305dd5.", ".5dd5333335dd5.", "..55555555555..", ".....5w125.....", ".....55555....." };
static const char *const SOCKET[] = {
  "55nn5555555", "3n5o5nn5n35", "5.555.5.55.", "...5....5..", "..5.....o.." };

// Small relief details use the same light as the aircraft, with much softer edges.
static const char *const OAK[] = {
  "...111...", "..10012..", ".1011122.", "10111112.", "111212223",
  "212222233", ".23323332", "..3333322", "....332.." };
static const char *const HOUSE[] = {
  "......3...", "..kkkkkk..", ".k11122kk.", "k112222kkk", "kkkkkkkkkk",
  ".000000123", ".031033123", ".000033123", ".111122223", "..33333333" };
static const char *const MILL[] = {
  ".....3.....", "....303....", "...30123...", "..3011223..", ".333333333.",
  "..0000013..", "..0030013..", "..0000013..", "..1111123..", ".300000013.",
  ".300330013.", ".300330013.", "33333333333" };
static const char *const LIGHTHOUSE[] = {
  "....3....", "...3n3...", "..3bnn3..", ".3333333.", "..30w03..",
  "..33133..", ".3333333.", "..30013..", "..30013..", "..3abn3..",
  ".3abbbn3.", ".3000013.", ".3000013.", ".3000113.", "333333333" };
static const char *const WAVE[] = { "..111....", ".0...001.", "2.....122", "....22..." };
static const char *const REEF[] = { "..22......", ".2112..22.", "2113321223", "0000011111", "..11......" };
static const char *const ISLE[] = {
  ".........111...22...........", "........12221.1221..........",
  "............222.............", ".........12232221...........",
  "........12..32..21..........", "........2...23...2..........",
  "............23..............", "......2222211232222.........",
  "....22111111233211122.......", "..221111111123333211122.....",
  "..21111111112222211111122...", ".2111111111111111111111122..",
  "220000111111111111110000022.", "2222210000000000000012222222",
  ".2222221111111111122222222..", ".....222222222222222222....." };
static const char *const CLOUD[] = {
  "............000000....................",
  "..........0000000000..................",
  ".........000000000000.................",
  "........00000000000000..0000..........",
  "....00000000000000000000000000........",
  "..00000000000000000000000000000.......",
  ".000000000000000000000000000000.......",
  ".0000000000000000000000000000010000...",
  "000000000000000000000000000011000000..",
  "1000000000000000000000000111100000000.",
  ".1110000000110000000000111110000000011",
  "...111111111111111111111111111111111..",
  "...........11111111111111111.........." };

enum { PAPER, BAG, SHIP, ARMOR, BLIMP, POD };
enum { ENEMIES = 18, SHOTS = 32, ROUNDS = 12, STARS = 10, POPS = 16, DEBRIS = 8 };
enum { PAIRS = 20*PK_FPS, ESCORTS = 45*PK_FPS, CROSSINGS = 80*PK_FPS };
typedef struct {
  int live, kind, hp, age, timer, flash, group, side, grazed, fan;
  float x, y, home, speed, aim, drift, targetX, targetY;
} Enemy;
typedef struct { float x, y, vx, vy; int live, grazed; } Bullet;
typedef struct { float x, y; int age; } Pickup;
typedef struct { int x, y, n, color, life; } Points;
typedef struct { float x, y, vx, vy; int age, part; } Scrap;

typedef struct {
  float x, y, vx, vy, scroll, pace;
  int hearts, bombs, charge, level, safe, hurt, freeze, dead, firing, fireTap, bombTap;
  int t, mult, wave, next, stretch, boss, stage, group, chain, combo, pulse, bx, by;
  int pop, scrap, powered, volley;
  float botRoll, botPitch;
  Enemy foe[ENEMIES];  // The zeppelin and its engines occupy slots 0, 1 and 2.
  Bullet shots[SHOTS], rounds[ROUNDS];
  Pickup stars[STARS];
  Points points[POPS];
  Scrap wreck[DEBRIS];
} Patrol;
static Patrol g;

// One continuous chart, read from bottom to top. The bridge and its tank share a coordinate.
static const int coast[] = { 56,60,49,45,55,71,80,67,51,42,44,60,75,83,77,62,58,73,85,74,55,44,50,57,67,61,41,46,67,80,90,72 };
static const int river[] = { 138,126,129,144,151,143,126,119,124,140,153,158,150,135,143,157,160,151,141,120,105,118,125,111,117,128,143,134,130,142,159,153 };
static const int bridges[] = {53,319,621,828};
static int groundY(int y) { return ((y + (int)g.scroll + 128) & 1023) - 128; }
static int contour(const int *line, int y) {
  int j = (y & 1023) >> 5;
  return (line[j]*(32-(y&31)) + line[(j+1)&31]*(y&31) + 16) >> 5;
}
static void field(int x, int y, int w, int h, int tilt) {
  pk_box(x+2, y, w-4, h, LCD3);
  pk_box(x, y+2, w, h-4, LCD3);
  pk_box(x+1, y+1, w-3, h-3, LCD1);
  pk_box(x+2, y, w-5, 1, LCD0);
  if (w>h && !tilt) {
    for (int i=3; i<h-3; i+=4) pk_box(x+2,y+i,w-5,2,LCD2);
  } else {
    for (int i = 4; i < w-5; i += 4) {
      int d = tilt ? 3 : 0;
      pk_line(x+i, y+2, x+i-d, y+h-4, LCD2);
      pk_line(x+i+1, y+2, x+i+1-d, y+h-4, LCD2);
    }
  }
  pk_box(x+2,y+2,2,2,LCD0);
  pk_box(x+w-5,y+h-5,3,2,LCD2);
  if (tilt) pk_art(PK_ART(OAK),x+w-6,y+h-6,0);
}
static void grove(int x, int y) {
  pk_art(PK_ART(OAK), x+4, y-4, 0);
  pk_art(PK_ART(OAK), x-2, y, 0);
  pk_art(PK_ART(OAK), x+8, y+3, 0);
}
static void hamlet(int x, int y, int mill) {
  pk_box(x-2, y+9, 33, 3, LCD1);
  pk_box(x+10, y+5, 3, 19, LCD1);
  pk_art(PK_ART(HOUSE), x, y, 0);
  pk_art(PK_ART(HOUSE), x+1, y+14, 0);
  pk_art(PK_ART(OAK), x+15, y+14, 0);
  if (mill) {
    pk_art(PK_ART(MILL), x+16, y-4, 0);
    for (int i = 0; i < 4; ++i) {
      float a = (g.t%360)*0.0174533f + i*1.5708f;
      int dx = pk_round(8*pk_cos(a)), dy = pk_round(8*pk_sin(a));
      pk_line(x+21,y+1,x+21+dx,y+1+dy,LCD3);
      pk_line(x+21+dx/2,y+1+dy/2,x+21+dx,y+1+dy,LCD0);
    }
    pk_dot(x+21, y+1, LCD4);
  } else {
    pk_art(PK_ART(HOUSE), x+16, y, 0);
    pk_art(PK_ART(OAK), x+25, y-5, 0);
  }
}
static void bridge(int x, int y) {
  for (int i=0; i<4; ++i) {
    pk_line(x-43,y-8+i,x-33,y+i-1,LCD1);
    pk_line(x+33,y+i-1,x+43,y+6+i,LCD1);
  }
  pk_box(x-33,y-1,67,4,LCD1);
  pk_box(x-23,y-6,47,14,LCD3);
  pk_box(x-14,y+7,29,2,LCD4);
  for (int i=-12; i<=12; i+=12) {
    pk_box(x+i-2,y+6,4,5,LCD4);
    pk_box(x+i-2,y+8,2,3,LCD2);
    pk_box(x+i-3,y+11,6,1,LCD1);
  }
  pk_box(x-22,y-5,45,10,LCD1);
  pk_box(x-22,y-4,45,1,LCD0);
  for (int i = -20; i <= 20; i += 4) {
    pk_box(x+i, y-3, 1, 7, LCD2);
    if (i%8) {
      pk_box(x+i-1, y-7, 3, 3, LCD3); pk_box(x+i-1, y-7, 2, 1, LCD0);
      pk_box(x+i-1, y+4, 3, 3, LCD3); pk_box(x+i-1, y+4, 2, 1, LCD0);
    }
  }
}
static void cloud(int x, int y) {
  static const int8_t span[][2] = {
    {13,20},{10,23},{9,24},{8,25},{8,26},{4,31},{2,33},{1,34},
    {0,34},{0,39},{0,41},{1,42},{3,42},{5,40},{12,37},{16,25} };
  for (int i = 0; i < 16; ++i)
    pk_dim(x+span[i][0],y+i,span[i][1]-span[i][0],1);
}
static void terrain(void) {
  pk_clear(LCD2);
  static const int8_t surf[] = {0,0,1,1,2,3,3,3,3,2,2,1,0,-2,-2,-3,-3,-3,-2,-1,-1,0,0,0};
  for (int y = PK_HUD; y < PK_H; ++y) {
    int m = (y - (int)g.scroll) & 1023;
    int x=contour(coast,m)+surf[(m>>1)%24], r=contour(river,m);
    int a=surf[((m>>1)+(g.t/10))%24];
    int w = 11 + pk_round(2*pk_sin(m*0.06136f));
    pk_box(0,y,x-15+surf[m/5%24],1,LCD3);
    if (a>=1) pk_box(x-10+a,y,1,1,LCD1);
    pk_box(x-5+a/2,y,5,1,LCD1);
    pk_box(x-3+a/2,y,2+(a>1),1,LCD0);
    pk_box(x-1+a/2,y,8+(m/6%3),1,LCD1);
    pk_box(x+5+(m/6%3),y,2,1,LCD3);
    pk_box(r-w-4,y,2*w+9,1,LCD1);
    pk_box(r-w-2,y,2*w+5,1,LCD2);
    pk_box(r-w,y,2*w,1,LCD3);
    if (m%13 < 5) pk_box(r+w+2,y,1,1,LCD0);
    if (m%18 == 12) pk_box(x+2,y,2,1,LCD2);
    if (m%18 == 10) pk_dot(x+1,y,LCD2);
  }
  for (int i = 0; i < 8; ++i) {
    int y = groundY(i*128);
    if (y < -116 || y >= PK_H) continue;
    for (int k = 0; k < 5; k++) {
      int j = i*128+12+k*25, h = y+12+k*25;
      int x = 4+((k*17+i*7)%28);
      int b = (g.t/16+k+i)%6;
      if (b<4) pk_art(PK_ART(WAVE), x+b/3, h, b==1 ? PK_FLASH(LCD2) : 0);
      pk_box(x-4,h+4,6,1,LCD2); pk_box(x+4,h+6,3,1,LCD2);
      int r=contour(river,j)-8+(k*5%14);
      pk_box(r,h+b/3,5,1,LCD2);
      pk_box(r-2,h+3,3,1,LCD2);
      if (b==1) pk_box(r+1,h,3,1,LCD1);
      if (coast[j>>5]>62) {
        pk_box(x+18,h+12,8,1,LCD2);
        pk_box(x+23,h+14,3,1,LCD2);
      }
    }
    int cliff=contour(coast,i*128+72);
    if (cliff>52) pk_art(PK_ART(REEF),cliff-17,y+72,0);
  }
  static const int islands[]={177,421,939};
  for (int i=0; i<3; ++i) {
    int y=groundY(islands[i]);
    if (y>-16 && y<PK_H) pk_art(PK_ART(ISLE),37+i*2,y,0);
  }
  static const int lots[][5] = {
    {72,2,32,19,1},{149,9,31,26,0},{58,68,25,27,0},{86,70,22,18,1},{173,83,28,28,1},
    {163,144,24,35,1},{156,181,33,19,0},{140,248,40,19,1},{70,262,27,34,0},
    {65,344,34,22,0},{103,344,25,28,1},{99,390,21,28,0},{161,408,34,21,0},
    {75,477,25,29,1},{104,470,33,18,1},{102,550,20,31,0},{168,565,28,25,1},
    {139,633,36,16,1},{139,652,26,21,0},{148,700,39,22,0},{69,699,25,18,1},
    {139,772,25,35,1},{84,789,23,17,0},{62,843,31,28,1},{96,843,17,15,1},
    {161,888,31,20,0},{103,939,30,32,1},{169,993,30,21,0} };
  for (unsigned i=0; i<sizeof lots/sizeof *lots; i++) {
    const int *f=lots[i]; int y=groundY(f[1]);
    if (y > -f[3] && y < PK_H) field(f[0],y,f[2],f[3],f[4]);
  }
  static const int trees[][2] = {
    {93,30},{175,48},{72,100},{104,113},{93,162},{159,215},{88,242},{110,286},{60,308},
    {69,331},{121,377},{165,391},{104,434},{175,457},{114,502},{87,536},{175,555},
    {94,595},{149,617},{68,653},{80,687},{167,740},{83,763},{170,805},{105,817},
    {52,839},{174,877},{95,915},{158,924},{135,985},{86,1017} };
  for (unsigned i=0; i<sizeof trees/sizeof *trees; ++i) {
    int y=groundY(trees[i][1]);
    if (y>-12 && y<PK_H+4) grove(trees[i][0],y);
  }
  static const int towns[][2] = { {157,57},{85,122},{140,223},{173,301},{88,445},{95,515},
    {152,595},{63,661},{144,748},{77,817},{76,883},{102,994} };
  for (unsigned i=0; i<sizeof towns/sizeof *towns; ++i) {
    int y=groundY(towns[i][1]);
    if (y>-24 && y<PK_H+8) hamlet(towns[i][0],y,i%3==0);
  }
  for (int i=0; i<4; ++i) {
    int y=groundY(bridges[i]);
    if (y>-10 && y<PK_H+8) bridge(contour(river,bridges[i]),y);
    int j=33+i*256;
    y=groundY(j);
    if (y>-16 && y<PK_H) {
      int x=contour(coast,j)+7;
      pk_art(PK_ART(LIGHTHOUSE),x,y,0);
      if (g.t%112<17) pk_box(x+3,y+4,3,1,CREAM);
    }
  }
  for (int i=0; i<3; i++)
    cloud(((i*81+g.t/5+26)%258)-46, ((i*105+g.t/3+(int)g.scroll+92)%256)-32);
  for (int i=0; i<2; ++i) {
    int y=(int)(g.scroll+g.t*0.48f+i*128+92)%256-22;
    int x=(i ? 167 : -19)+pk_round(pk_sin(g.t*0.012f)*10);
    pk_art(PK_ART(CLOUD),x,y,i ? PK_FLIP_X : 0);
    pk_box(x+11,y+15,16,1,LCD1);
    pk_box(x+30,y+14,5,1,LCD1);
  }
}

static float sq(float x) { return x*x; }

static void award(float x, float y, int n, int color) {
  int value = n*g.mult;
  pk_add(value);
  // A close pass through a whole fan should read as one reward.
  if (y<32 || color==AQUA) x+=x<96 ? 17 : -17;
  x=pk_clamp(x,12,179);
  y=pk_clamp(y-10,27,123);
  for (int i=0; i<POPS; ++i) {
    Points *p=&g.points[i];
    if (p->life<9 || p->n<0 || pk_absf(p->x-x)>16 || pk_absf(p->y-y)>11) continue;
    if (color==p->color) {
      p->n+=value;
      p->life=38;
      return;
    }
    y+=y<32 ? 11 : -11;
  }
  g.points[g.pop++ % POPS]=(Points){pk_round(x),pk_round(y),value,color,38};
}
static void scatter(float x, float y, int part) {
  g.wreck[g.scrap++ % DEBRIS] = (Scrap){x,y,pk_unit()*1.6f-0.8f,-0.9f,1,part};
}
static void star(float x, float y) {
  for (int i=0; i<STARS; ++i) if (!g.stars[i].age) {
    g.stars[i]=(Pickup){pk_clamp(x,11,181),y,1};
    return;
  }
}
static void clearSky(void) {
  for (int i=0; i<ROUNDS; ++i) {
    Bullet *b=&g.rounds[i];
    if (b->live) pk_burst(b->x,b->y,3,0.7f,CREAM,ORANGE);
    b->live=0;
  }
}
static void breakPod(Enemy *e) {
  if (!e->live) return;
  e->live=0;
  scatter(e->x,e->y,1);
  pk_burst(e->x,e->y,10,1.2f,GOLD,WINE);
  award(e->x+(e->x<g.foe[0].x ? -17 : 17),e->y,60,GOLD);
  pk_sound(S_BOOM);
  pk_buzz(PK_MEDIUM);
  g.freeze=3;
}
static void finishBoss(int won) {
  if (won) {
    Enemy *e=&g.foe[0];
    breakPod(&g.foe[1]); breakPod(&g.foe[2]);
    clearSky();
    for (int i=-1; i<=1; ++i) {
      pk_burst(e->x+i*17,e->y,13,1.7f,ORANGE,CREAM);
      star(e->x+i*19,e->y+4);
      scatter(e->x+i*16,e->y,0);
    }
    award(e->x,e->y,350,GOLD);
    pk_sound(S_WIN);
    pk_buzz(PK_HEAVY);
    g.freeze=4;
  }
  for (int i=0; i<3; i++) g.foe[i].live=0;
  g.boss=0;
  ++g.stage;
  g.stretch=0;
  g.next=70;
}
static void hit(Enemy *e, int damage) {
  // A spray can hit several engines, but all its pellets make one hole in the hull.
  if (damage==1 && e->kind>=BLIMP && e->flash) return;
  e->hp-=damage;
  e->flash=5;
  if (e->kind==BLIMP) {
    // Even a straight volley down the middle cracks the two engine mounts in turn.
    if (e->hp<=24) breakPod(&g.foe[1]);
    if (e->hp<=12) breakPod(&g.foe[2]);
    if (e->hp<=0) finishBoss(1);
    return;
  }
  if (e->hp>0) {
    if (e->hp%2) pk_sound(S_TICK);
    return;
  }
  if (e->kind==POD) { breakPod(e); return; }
  e->live=0;
  int complete=e->group>0;
  for (int j=3; j<ENEMIES; ++j)
    if (g.foe[j].live && g.foe[j].group==e->group) complete=0;
  if (complete) star(e->x,e->y);
  if (g.chain<9) g.chain++;
  g.combo=138;
  award(e->x,e->y,10*(1+e->kind)+5*(g.chain-1),g.chain>=3 ? GOLD : CREAM);
  pk_burst(e->x,e->y,9,1.25f,GOLD,e->kind==SHIP ? AQUA : ORANGE);
  scatter(e->x,e->y,0);
  pk_sound(e->kind==SHIP ? S_SPLASH : S_HIT);
  pk_buzz(PK_LIGHT);
  if (g.freeze<2) g.freeze=2;
}
static void bomb(void) {
  g.bombs--;
  g.bombTap=0;
  g.pulse=35;
  g.bx=pk_round(g.x); g.by=pk_round(g.y);
  pk_sound(S_BOOM); pk_buzz(PK_HEAVY);
  clearSky();
  for (int i=3; i<ENEMIES; ++i) {
    Enemy *e=&g.foe[i];
    if (e->live && e->age>=0 && e->y>=PK_HUD-2) hit(e,100);
  }
  if (g.boss && g.foe[0].y>=PK_HUD) {
    breakPod(&g.foe[1]); breakPod(&g.foe[2]);
    hit(&g.foe[0],14);
  }
  if (g.safe<55) g.safe=55;
  pk_burst(g.x,g.y,18,2.0f,CREAM,AQUA);
  g.freeze=4;
}
static void hurt(void) {
  if (g.safe || g.dead) return;
  --g.hearts;
  if (g.level) --g.level;
  g.chain=g.combo=0;
  g.safe=120;
  g.hurt=14;
  g.freeze=4;
  pk_burst(g.x,g.y,14,1.25f,ORANGE,RED);
  g.points[g.pop++ % POPS]=(Points){pk_round(g.x),pk_round(g.y)-6,-1,RED,42};
  pk_buzz(PK_HEAVY);
  if (g.hearts) pk_sound(S_HURT);
  else {
    g.dead=32;
    pk_sound(S_BOOM);
    scatter(g.x,g.y,0);
    pk_burst(g.x,g.y,22,1.85f,GOLD,CREAM);
  }
}
// Wait for separation so a collision on the next step cannot also pay.
static void graze(float x, float y, int *state, float distance2) {
  if (*state==2) return;
  if (g.safe) { *state=0; return; }
  if (distance2<sq(12)) { *state=1; return; }
  if (!*state) return;
  *state=2;
  award(x,y,15,AQUA);
  pk_burst(x,y,3,0.65f,AQUA,CREAM);
  pk_sound(S_COIN);
  pk_buzz(PK_LIGHT);
}
static void collect(void) {
  for (int i=0; i<STARS; ++i) {
    Pickup *s=&g.stars[i];
    if (!s->age) continue;
    ++s->age;
    float dx=g.x-s->x, dy=g.y-s->y, d=sq(dx)+sq(dy);
    if (d<sq(16)) {
      s->age=0;
      pk_burst(s->x,s->y,8,1.0f,CREAM,GOLD);
      int power=++g.charge==3;
      if (power) {
        g.charge=0;
        g.powered=35;
        if (g.level<3) ++g.level;
      }
      pk_sound(power ? S_POWER : S_GEM);
      pk_buzz(power ? PK_MEDIUM : PK_LIGHT);
      award(g.x,g.y-8,power ? 100 : 25,GOLD);
    } else {
      s->y+=0.40f+g.pace*0.16f;
      s->x+=0.17f*pk_cos(s->age*0.062f);
      if (d<sq(31)) { s->x+=dx*0.095f; s->y+=dy*0.095f; }
      if (s->y>138) s->age=0;
    }
  }
}

static Enemy *spawn(int kind, float x, float y, int group, int side, int wait) {
  for (int i=3; i<ENEMIES; ++i) {
    Enemy *e=&g.foe[i];
    if (e->live) continue;
    *e=(Enemy){.live=1, .kind=kind, .x=x, .home=x, .y=y, .side=side,
               .group=group, .age=-wait, .hp=kind+1, .timer=36};
    if (kind==PAPER) {
      e->speed=0.54f+pk_minf(0.38f,g.t*0.000065f);
      e->drift=pk.frame<PAIRS ? 3 : 12;
      if (side && pk.frame<PAIRS) e->timer=-1;
      else e->timer=34+side*6;
    }
    if (kind==BAG) e->timer=37+side*8;
    return e;
  }
  return 0;
}
static void formation(void) {
  // The first flight teaches a sweep across the row. Later rows bank as a unit.
  int n=g.wave++, group=++g.group;
  int k=n%8;
  float x=pk_clamp(g.x,51,141);
  if (n==0 || k==3 || k==5) x=96;
  else if (k==1) x=g.x>92 ? 50 : 140;
  else x=pk_clamp(x+pk_range(-36,36),48,144);
  if (pk.frame>=CROSSINGS && (k==1 || k==5)) {
    // Two pairs cross the river in opposite directions, with a gap between flights.
    for (int i=-1; i<=1; i+=2) {
      if (i==1) group=++g.group;
      for (int j=0; j<2; j++) {
        Enemy *e=spawn(PAPER,96+i*(47+22*j),1,group,j,38+i*14);
        if (e) e->drift=-i*103;
      }
    }
  } else if (k==2 || k==6) {
    spawn(SHIP,22,-1,group,0,26);
    if (pk.frame>=ESCORTS) spawn(BAG,pk_range(98,159),-1,++g.group,0,45);
  } else if (k==1 || k==4 || k==7) {
    if (pk.frame>=PAIRS && k!=1) {
      spawn(BAG,x-27,-1,group,-1,24);
      spawn(BAG,x+27,-1,group, 1,32);
    } else spawn(BAG,x,-1,group,0,23);
  } else {
    int width=pk.frame>=ESCORTS ? 2 : 1;
    if (width==2) x=pk_clamp(x,67,125);
    for (int i=-width; i<=width; ++i) {
      int wait=width==2 ? (2-(int)pk_absf(i))*11 : 0;
      Enemy *e=spawn(PAPER,x+i*23,n==0 ? 24 : 1,group,i,n==0 ? 0 : 25+wait);
      if (e && !n) e->speed=0.34f;
    }
  }
  g.next=n==0 ? 58 : pk_round(126-pk_minf(41,g.t*0.008f)-g.pace*18);
}
static int hullStrength(void) { return 37+(int)pk_minf(30,g.stage*8); }
static void zeppelin(void) {
  g.boss=1;
  g.foe[0]=(Enemy){.live=1,.kind=BLIMP,.hp=hullStrength(),.x=96,.y=-13,.timer=57};
  for (int j=1; j<=2; ++j)
    g.foe[j]=(Enemy){.live=1,.kind=POD,.hp=7,.x=96,.y=-13,.timer=30+j*26};
  pk_sound(S_WHOOSH);
}
static void patrol(void) {
  g.scroll+=0.42f+g.pace*0.40f;
  if (g.scroll>=1024) g.scroll-=1024;
  if (g.boss) {
    int age=++g.boss;
    Enemy *e=&g.foe[0];
    e->x=96+55*pk_sin((age-56)*0.017f)*pk_minf(1,age/135.0f);
    e->y=age<80 ? age*0.63f-13 : 37+3*pk_sin((age-80)*0.032f);
    if (age>960) e->y-=0.76f*(age-960);
    for (int i=1; i<=2; ++i) {
      g.foe[i].x=e->x+(i==1 ? -16 : 16);
      g.foe[i].y=e->y+10;
    }
    if (age>1040) finishBoss(0);
    return;
  }
  int left=1720-++g.stretch;
  if (!left) { zeppelin(); return; }
  if (left>115) {
    // Reward quick clears with another target while the last star is still falling.
    int flying=0;
    for (int i=3; i<ENEMIES; ++i)
      if (g.foe[i].live && g.foe[i].y<92) flying=1;
    if (!flying && g.next>24) g.next=24;
    if (--g.next<=0) formation();
  }
  if (left>210) for (int i=0; i<4; ++i) {
    if (groundY(bridges[i])==-16) {
      int here=0;
      for (int k=3; k<ENEMIES; k++) if (g.foe[k].live && g.foe[k].kind==ARMOR) here=1;
      if (!here) spawn(ARMOR,contour(river,bridges[i]),-16,++g.group,i,0);
    }
  }
}

static int muzzle(const Enemy *e) {
  return e->kind==BAG || e->kind==BLIMP ? 10 : 5;
}
static int turret(const Enemy *e) { return e->kind==ARMOR || e->kind==SHIP; }
static float gunX(const Enemy *e) { return e->x+(turret(e) ? pk_sin(e->aim)*6 : 0); }
static float gunY(const Enemy *e) { return e->y+(turret(e) ? pk_cos(e->aim)*6 : muzzle(e)); }
static void fireFan(Enemy *e) {
  int count=e->fan;
  float v=0.84f+pk_minf(0.33f,g.t*0.000053f);
  float x=gunX(e), y=gunY(e);
  if ((!turret(e) && g.y<y+8) || sq(g.x-x)+sq(g.y-y)<sq(27)) return;
  int free=0;
  for (int i=0; i<ROUNDS; ++i) if (!g.rounds[i].live) ++free;
  if (free<count) return;
  for (int i=0,j=0; i<ROUNDS && j<count; i++) if (!g.rounds[i].live) {
    float offset=j-(count-1)*0.5f, a=e->aim+offset*0.33f;
    float left=x+5*offset*pk_cos(e->aim), top=y-5*offset*pk_sin(e->aim);
    g.rounds[i]=(Bullet){left,top,pk_sin(a)*v,pk_cos(a)*v,1,0};
    ++j;
  }
  pk_sound(S_MOVE);
}
static void enemyGun(Enemy *e) {
  if (e->timer<0 || e->y<19 || e->y>90 || (e->kind>=BLIMP && g.boss>950)) return;
  int k=e->kind;
  // Ground crews can turn, but only aim at the position seen on the warning.
  if (--e->timer==20 && (turret(e) || g.y>e->y+muzzle(e)+10)) {
    e->targetX=g.x;
    e->targetY=g.y;
    e->aim=k==PAPER ? 0 : pk_clamp(pk_atan2(g.x-e->x,pk_maxf(24,g.y-e->y-muzzle(e))),-1.12f,1.12f);
    e->fan=k==SHIP || k==BLIMP ? 3 : (k==BAG && pk.frame>=ESCORTS) ? 2 : 1;
  }
  if (e->fan && turret(e)) e->aim=pk_atan2(e->targetX-e->x,e->targetY-e->y);
  if (e->timer) return;
  if (e->fan) fireFan(e);
  e->fan=0;
  switch (k) {
    case PAPER: e->timer=-1; break;
    case POD:   e->timer=112; break;
    case BLIMP: e->timer=g.stage ? 69 : 88; break;
    case ARMOR: e->timer=66; break;
    default:    e->timer=94; break;
  }
}
static void enemies(void) {
  for (int i=0; i<ENEMIES; ++i) {
    Enemy *e=&g.foe[i];
    if (!e->live) continue;
    if (e->flash) --e->flash;
    if (++e->age<0) continue;
    if (e->kind==PAPER) {
      e->y+=e->speed+g.pace*0.27f;
      if (pk_absf(e->drift)>20) e->x=e->home+e->drift*pk_clamp(e->age/128.0f,0,1);
      else e->x=e->home+e->drift*pk_sin(e->age*0.043f);
    } else if (e->kind==BAG) {
      e->y+=0.33f+g.pace*0.24f;
      e->x=e->home+13*pk_sin(e->age*0.036f);
    } else if (e->kind==SHIP) {
      e->y+=0.39f+g.pace*0.27f;
      e->x=e->home+6*pk_sin(e->age*0.028f);
    } else if (e->kind==ARMOR) {
      e->y=groundY(bridges[e->side]);
      e->x=e->home+12*pk_sin(e->age*0.023f);
    }
    if (e->y>141 || (e->kind==ARMOR && e->y< -16)) {
      // An incomplete flight drops no star, even if the last straggler is shot.
      int escaped=e->group;
      for (int j=3; j<ENEMIES; ++j)
        if (g.foe[j].group==escaped) g.foe[j].group=0;
      e->live=0;
      continue;
    }
    enemyGun(e);
  }
}
static void shoot(void) {
  for (int i=0; i<=g.level; ++i) {
    int lane=2*i-g.level;
    float dx=lane*(g.level==1 ? 4.0f : 3.0f);
    float speed=lane*(g.level==1 ? 0.12f : 0.16f);
    for (int j=0; j<SHOTS; ++j) if (!g.shots[j].live) {
      g.shots[j]=(Bullet){g.x+dx,g.y-(lane ? 5 : 10),speed,-3.35f,1,0};
      break;
    }
  }
  g.firing=10;
  g.fireTap=0;
  pk_sound(g.volley++%2 ? S_TICK : S_SHOOT);
}
static void bullets(void) {
  for (int i=0; i<SHOTS; ++i) {
    Bullet *b=&g.shots[i];
    if (!b->live) continue;
    b->x+=b->vx; b->y+=b->vy;
    if (b->y<PK_HUD-2 || b->x<0 || b->x>=PK_W) { b->live=0; continue; }
    int first=-1;
    for (int j=0; j<ENEMIES; ++j) {
      Enemy *e=&g.foe[j];
      if (!e->live || e->age<0 || e->y<PK_HUD+5) continue;
      float w=e->kind==BLIMP ? 26 : 8, h=e->kind==POD ? 6 : 9;
      if (pk_absf(e->x-b->x)<=w && pk_absf(e->y-b->y)<=h && (first<0 || e->y>g.foe[first].y))
        first=j;
    }
    if (first>=0) {
      hit(&g.foe[first],1);
      b->live=0;
    }
  }
  for (int i=0; i<ROUNDS; ++i) {
    Bullet *b=&g.rounds[i];
    if (!b->live) continue;
    b->x+=b->vx; b->y+=b->vy;
    if (b->x< -4 || b->x>196 || b->y>132 || b->y<PK_HUD-4) { b->live=0; continue; }
    float dx=b->x-g.x, dy=b->y-g.y, d=sq(dx)+sq(dy);
    if (d<sq(5)) { hurt(); b->live=0; }
    else graze(b->x,b->y,&b->grazed,d);
  }
  for (int i=0; i<ENEMIES; ++i) {
    Enemy *e=&g.foe[i];
    if (!e->live || e->age<0 || e->kind==ARMOR || e->kind==SHIP) continue;
    float dx=pk_absf(g.x-e->x), dy=pk_absf(g.y-e->y);
    if (dx<(e->kind==BLIMP ? 24 : 7) && dy<7) hurt();
    else if (i>=3) graze(e->x,e->y,&e->grazed,sq(dx)+sq(dy));
  }
}

static float axis(float v) {
  float a=pk_clamp((pk_absf(v)-0.065f)/0.55f,0,1);
  return v<0 ? -a : a;
}
static void start(void) {
  g=(Patrol){.x=96,.y=79,.hearts=3,.bombs=2,.mult=1,.next=1};
}
static void step(const PkPad *p) {
  if (p->pressed & PK_A) g.fireTap=6;
  if (p->pressed & PK_X) g.bombTap=6;
  if (g.freeze) { --g.freeze; return; }
  pk_bits_step();
  for (int i=0; i<POPS; ++i) if (g.points[i].life) --g.points[i].life;
  for (int i=0; i<DEBRIS; ++i) {
    Scrap *s=&g.wreck[i];
    if (!s->age) continue;
    s->x+=s->vx; s->vy+=0.10f; s->y+=s->vy;
    if (s->age%5==0) pk_puff(s->x,s->y,2,LCD3);
    if (++s->age>36) s->age=0;
  }
  if (g.dead) {
    if (--g.dead==0) { g.dead=1; pk_over(); }
    return;
  }
  ++g.t;
  if (g.hurt) --g.hurt;
  if (g.safe) --g.safe;
  if (g.pulse) --g.pulse;
  if (g.powered) --g.powered;
  if (g.combo && !--g.combo) g.chain=0;
  g.vx=pk_mix(g.vx,2.03f*axis(p->roll),0.34f);
  g.vy=pk_mix(g.vy,1.66f*axis(p->pitch),0.34f);
  g.x=pk_clamp(g.x+g.vx,13,178);
  g.y=pk_clamp(g.y+g.vy,32,115);
  g.pace=pk_clamp(p->throttle/0.70f,0,1);
  g.mult=1+(p->throttle>=0.29f)+(p->throttle>=0.59f);
  if (g.bombTap && g.bombs && !g.pulse) bomb();
  if (g.firing) --g.firing;
  if (((p->keys & PK_A) || g.fireTap) && !g.firing) shoot();
  if (g.fireTap) --g.fireTap;
  if (g.bombTap) --g.bombTap;
  patrol();
  enemies();
  bullets();
  if (!g.dead) collect();
}

static void shadow(int x, int y, int w) {
  pk_dim(x-w+3,y-3,2*w-5,1);
  pk_dim(x-w+1,y-2,2*w-1,1);
  pk_dim(x-w,y-1,2*w+1,3);
  pk_dim(x-w+2,y+2,2*w-3,1);
}
static void planeShadow(int x, int y) {
  static const int8_t width[]={2,3,3,4,5,10,12,13,13,12,5,3,2,2,4,6,6,2};
  for (int j=0; j<18; ++j) pk_dim(x-width[j],y+j-9,1+2*width[j],1);
}
static void player(void) {
  int x=pk_round(g.x), y=pk_round(g.y), bank=g.vx>0.65f ? 1 : g.vx< -0.65f ? -1 : 0;
  if (g.dead && g.dead<27) return;
  if (g.safe && !g.dead) {
    int c=g.t%12<6 ? AQUA : CREAM;
    for (int i=-1; i<=1; i+=2) {
      pk_box(x+i*15,y-2,1,6,c);
      pk_box(x+i*14,y-5,1,3,c);
      pk_box(x+i*14,y+4,1,3,c);
      pk_box(x+i*13,y-7,1,2,c);
      pk_box(x+i*13,y+7,1,2,c);
    }
  }
  for (int i=-1; i<=1; i+=2) {
    int j=(g.t/2+(i==1 ? 2 : 0))%5;
    pk_box(x+9*i-bank,y+5+j,1,3,LCD0);
    if (g.pace>0.48f) pk_box(x+9*i-2*bank,y+10+j,1,2,LCD1);
  }
  int hit=g.hurt>5, phase=g.t/2%4;
  PkArt prop=phase==1 ? PK_ART(PROP_B) : phase==3 ? PK_ART(PROP_C) : PK_ART(PROP_A);
  pk_art(prop,x-6,y-12+hit*2,phase==2 ? PK_FLIP_X : 0);
  if (bank && !hit) pk_art(PK_ART(BANK),x-(bank>0 ? 13 : 10),y-6,bank<0 ? PK_FLIP_X : 0);
  else pk_art(PK_ART(WINGS),x-13,y-5+hit,0);
  pk_art(hit ? PK_ART(CRUMPLED) : PK_ART(FUSE),x-7,y-9+hit*2,0);
  if (!hit) {
    int tip=bank<0 ? PK_FLIP_X : 0;
    if (g.t%20<10) pk_art(PK_ART(SCARF_A),x-(tip ? 0 : 11),y+1,tip);
    else pk_art(PK_ART(SCARF_B),x-(tip ? 0 : 8),y+1,tip);
    if (g.t%150>145) pk_box(x-1,y-1,3,1,NAVY);
    if (g.firing>8) {
      if (!(g.level&1)) pk_box(x-1,y-13,3,2,CREAM);
      if (g.level) for (int i=-1; i<=1; i+=2) pk_box(x+i*5-1,y-7,3,2,CREAM);
    }
  }
}
static void glint(int x, int y) {
  pk_box(x-2,y,5,1,CREAM);
  pk_box(x,y-2,1,5,CREAM);
}
static void paintEnemy(const Enemy *e) {
  int x=pk_round(e->x), y=pk_round(e->y), k=e->kind;
  if (e->age<0 || y<PK_HUD-2) {
    if (k!=POD) pk_art(PK_ART(POINT),x-3,12+(g.t/7%2),0);
    return;
  }
  if (k==PAPER) {
    pk_art(PK_ART(DART),x-8,y-6,0);
    if ((e->age/13)%2) pk_dot(x-7,y-5,CREAM);
  } else if (k==BAG) {
    pk_art(PK_ART(BALLOON),x-8,y-10-(e->flash>2),0);
    if (e->age%120>114) pk_box(x-3,y-2,7,2,WINE);
  } else if (k==SHIP) {
    for (int i=-1; i<=1; i+=2) {
      int j=(e->age/4)%5;
      pk_line(x+i*6,y+4,x+i*10,y-3,LCD0);
      pk_line(x+i*10,y-4-j,x+i*12,y-10-j,LCD1);
      pk_box(x+i*3,y-10-j,2,4,LCD1);
    }
    pk_art(PK_ART(BOAT),x-7,y-9,0);
  } else if (k==ARMOR) {
    pk_art(PK_ART(TANK),x-8,y-7,0);
  } else if (k==BLIMP) {
    int radius=g.t%6<3 ? 6 : 3;
    pk_box(x-30,y-radius,2,radius*2+1,LCD5);
    pk_box(x-30,y-radius+1,1,radius*2-1,LCD0);
    pk_box(x-31,y-1,4,3,NAVY);
    pk_art(PK_ART(AIRSHIP),x-28,y-10,0);
    for (int j=1; j<=2; ++j) if (!g.foe[j].live) {
      int a=x+(j==1 ? -16 : 16);
      pk_art(PK_ART(SOCKET),a-5,y+5,j==2 ? PK_FLIP_X : 0);
      for (int h=0; h<3; ++h) {
        int t=(g.t+8*h+3*j)%24;
        int dx=pk_round(pk_sin((t+j)*0.4f)*2)-t/3;
        pk_disc(a+dx,y+9+t/2,t<8 ? 2 : 1,t<3 ? GOLD : t<13 ? LCD4 : LCD3);
      }
    }
    if (y>=27) {
      pk_box(x-19,y-15,39,3,LCD5);
      pk_box(x-18,y-14,pk_round(e->hp*37.0f/hullStrength()),1,e->hp<13 ? ORANGE : RED);
    }
    if (g.t%129>123) pk_box(x+17,y,5,1,WINE);
  } else {
    pk_art(PK_ART(ENGINE),x-7,y-4,0);
    pk_box(x-4,y+5,9,1,LCD5);
    if (g.t%4<2) pk_box(x-3,y+5,7,1,CREAM);
  }
  if (turret(e)) {
    int a=pk_round(gunX(e)), b=pk_round(gunY(e));
    pk_line(x-1,y,a-1,b,LCD5); pk_line(x+1,y,a+1,b,LCD5);
    pk_line(x,y-1,a,b-1,LCD5); pk_line(x,y+1,a,b+1,LCD5);
    pk_line(x,y,a,b,LCD1);
    pk_disc(a,b,1,LCD5); pk_dot(a-1,b,LCD0);
  }
  if (e->flash>=2) {
    int a=x+pk_round(pk_clamp(g.x-x,k==BLIMP ? -18 : -3,k==BLIMP ? 18 : 3));
    pk_disc(a,y+4,2,ORANGE); glint(a,y+4);
  }
  if (e->fan && e->y<=90) {
    x=pk_round(gunX(e)); y=pk_round(gunY(e));
    int r=e->timer<8 ? 2 : 1;
    pk_disc(x,y,r+1,WINE);
    pk_disc(x,y,r,GOLD); pk_dot(x,y,CREAM);
    for (int i=0; i<e->fan; ++i) {
      float bearing=e->aim+(i-0.5f*(e->fan-1))*0.66f;
      int a=x+pk_round(pk_sin(bearing)*9), b=y+pk_round(pk_cos(bearing)*9);
      pk_box(a-1,b-1,2,2,WINE); pk_dot(a-1,b-1,GOLD);
    }
  }
}
static void smallNumber(int x, int y, int n, int color) {
  int place=n>=100 ? 100 : n>=10 ? 10 : 1;
  for (; place; place/=10, x+=4)
    pk_art(PK_ART(MINI[n/place%10]),x,y,PK_FLASH(color));
}
static void points(void) {
  for (int i=0; i<POPS; ++i) {
    const Points *p=&g.points[i];
    if (!p->life) continue;
    int n=p->n<0 ? 1 : p->n, big=p->n<0 || n>=300;
    int h=(big ? 3 : 2)*(n<10 ? 1 : n<100 ? 2 : n<1000 ? 3 : 4);
    int x=pk_round(pk_clamp(p->x,h+2,189-h))-h;
    int y=pk_round(pk_clamp(p->y-17+p->life*0.36f,13,118));
    for (int j=0; j<5; j++) {
      int a=x+(j==0)-(j==1), b=y+(j==2)-(j==3), c=j==4 ? p->color : LCD5;
      if (big) pk_num(a,b,n,c);
      else smallNumber(a,b,n,c);
      if (p->n<0) pk_sign(a-5,b,'-',c);
    }
  }
}
static void hud(void) {
  pk_hud(g.hearts,3,-1);
  for (int i=0; i<2; ++i) pk_art(PK_ART(BOMB),31+i*9,1,g.bombs>i ? 0 : PK_FLASH(LCD2));
  for (int i=0; i<3; ++i) pk_art(PK_ART(BADGE),54+i*8,2,g.powered || g.charge>i ? 0 : PK_FLASH(LCD2));
  for (int i=0; i<=g.level; ++i) {
    pk_box(82+i*4,2,3,6,NAVY);
    pk_box(83+i*4,1,1,5,g.powered ? GOLD : AQUA);
  }
  if (g.chain>=2) {
    pk_box(105,2,16,6,LCD2);
    pk_box(105,2,pk_round(g.combo*16.0f/138),6,GOLD);
    pk_num(111,2,g.chain,LCD5);
  }
  int digits=1;
  for (int s=pk.score; s>=10; s/=10) ++digits;
  int left=189-digits*6-17;
  pk_box(left-2,1,15,9,LCD5);
  pk_sign(left,2,'x',CREAM);
  pk_num(left+6,2,g.mult,g.mult==1 ? LCD0 : g.mult==2 ? AQUA : GOLD);
}
static void draw(void) {
  terrain();
  for (int i=0; i<ENEMIES; i++) {
    const Enemy *e=&g.foe[i];
    if (e->live && e->age>=0 && e->kind!=ARMOR && e->kind!=POD)
      shadow(pk_round(e->x)+4,pk_round(e->y)+(e->kind==SHIP ? 6 : 10),e->kind==BLIMP ? 25 : 7);
  }
  if (!g.dead) planeShadow(pk_round(g.x)+6,pk_round(g.y)+10);
  points();
  for (int i=0; i<ENEMIES; i++) if (g.foe[i].live) paintEnemy(&g.foe[i]);
  if (g.pulse) {
    int r=(36-g.pulse)*6;
    pk_ring(g.bx,g.by,r,AQUA);
    pk_ring(g.bx,g.by,r+1,CREAM);
  }
  for (int i=0; i<DEBRIS; ++i) {
    const Scrap *s=&g.wreck[i];
    if (!s->age) continue;
    if (s->part) pk_art_turn(PK_ART(ENGINE),s->x,s->y,s->age*0.17f,1,0);
    else if (s->age<11) pk_art_mid(s->age<5 ? PK_ART(POP) : PK_ART(RING),s->x,s->y,0);
  }
  pk_bits_draw(0,0);
  for (int i=0; i<SHOTS; ++i) {
    const Bullet *b=&g.shots[i];
    if (b->live) pk_art(PK_ART(SHOT),pk_round(b->x)-1,pk_round(b->y)-3,0);
  }
  for (int i=0; i<STARS; ++i) {
    const Pickup *s=&g.stars[i];
    if (!s->age) continue;
    int x=pk_round(s->x), y=pk_round(s->y+pk_sin(s->age*0.10f));
    pk_art(PK_ART(STAR),x-6,y-6,0);
    if (s->age%48<10) glint(x-5,y-5);
    if (s->age%48>25 && s->age%48<36) glint(x+5,y+2);
  }
  player();
  // Hostile rounds have the last ink, even over a wing or an explosion.
  for (int i=0; i<ROUNDS; ++i) {
    const Bullet *b=&g.rounds[i];
    if (b->live) pk_art(PK_ART(SHELL),pk_round(b->x)-3,pk_round(b->y)-3,0);
  }
  hud();
}

// Pick a visible target, then compare the space in a few nearby lanes.
static float danger(float x, float y) {
  float cost=0;
  for (int i=0; i<ROUNDS; ++i) {
    const Bullet *b=&g.rounds[i];
    if (!b->live) continue;
    for (int t=7; t<=35; t+=7) {
      float u=pk_minf(1,t/19.0f);
      float d=sq(b->x+t*b->vx-pk_mix(g.x,x,u))+sq(b->y+t*b->vy-pk_mix(g.y,y,u));
      if (d<sq(14)) cost+=(196-d)*0.46f;
    }
  }
  for (int i=0; i<ENEMIES; ++i) {
    const Enemy *e=&g.foe[i];
    if (!e->live || e->y<15 || e->kind==SHIP || e->kind==ARMOR) continue;
    float d=sq(e->x-x)+sq(e->y+(e->kind==PAPER ? 15 : 7)-y);
    if (d<sq(16)) cost+=256-d;
  }
  return cost;
}
static void bot(PkPad *p) {
  p->keys=PK_A;
  p->throttle=g.boss || g.t%900>510 ? 0.66f : 0.37f;
  p->roll=g.botRoll;
  p->pitch=g.botPitch;
  if (g.freeze || g.t%7) return;
  float home=pk.demo ? 74 : 91;
  float tx=96+52*pk_sin(g.t*0.018f), ty=home+5*pk_sin(g.t*0.023f), best=400;
  for (int i=0; i<ENEMIES; ++i) {
    const Enemy *e=&g.foe[i];
    if (!e->live || e->y<21 || e->y>g.y-12) continue;
    float d=pk_absf(g.x-e->x)+0.56f*(g.y-e->y);
    if (d<best) { tx=e->x; best=d; }
  }
  for (int i=0; i<STARS; ++i) {
    const Pickup *s=&g.stars[i];
    if (!s->age || s->y>g.y+22) continue;
    float d=pk_absf(s->x-g.x)+0.35f*pk_absf(s->y-g.y);
    if (d<best+14 && d<75) {
      tx=s->x; ty=pk_clamp(s->y+10,home-19,home+6);
      best=d-14;
    }
  }
  float bx=tx, by=ty, least=1e6f;
  for (int i=-2; i<=2; ++i) for (int j=-1; j<=1; ++j) {
    float x=pk_clamp(i ? g.x+i*14 : pk_clamp(tx,g.x-28,g.x+28),14,177);
    float y=pk_clamp(ty+j*12,56,pk.demo ? 82 : 108);
    float d=pk_absf(x-tx)+pk_absf(y-ty)+0.11f*pk_absf(g.x-x);
    if (g.safe<15) d+=danger(x,y);
    if (d<least) { least=d; bx=x; by=y; }
  }
  if (least>119 && g.safe==0 && g.bombs) p->keys|=PK_X;
  p->roll=g.botRoll=pk_clamp((bx-g.x-1.8f*g.vx)*0.039f,-0.54f,0.54f);
  p->pitch=g.botPitch=pk_clamp((by-g.y-1.8f*g.vy)*0.041f,-0.45f,0.45f);
}

const PkGame pk_ace_patrol = {
  "ace-patrol", "ACE PATROL", "Tilt to fly, hold FIRE. BOMB clears the sky.", PK_FLIGHT,
  .left={PK_X,"BOMB","plain"}, .right={PK_A,"FIRE","fire"},
  .start=start, .step=step, .draw=draw, .bot=bot
};
