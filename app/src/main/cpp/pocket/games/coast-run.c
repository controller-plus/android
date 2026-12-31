// COAST RUN
#include "../pocket.h"

// One little roadster. The deck swings out under the cockpit in a slide.
static const char *const STRAIGHT[] = {
  "........555555555555555555555555........",
  ".......50wwwwwwwwwwwwwwwwwwwww025.......",
  "......50waaaaaaawwaaaaaaaaaaaab225......",
  "..555.5waaaaaaawwaaaaa555555aaab25.555..",
  ".5wor55bbbbbbbbbbaaaa53333335bbb255rrd5.",
  ".5rrd555555555555555554444445555555ddd5.",
  "..555roww55555555555554444445rrrdd5555..",
  "...5owwrrr555555555555555555rrrrrrrd5...",
  "..5owrrrrroooooooooooooooooooorrrrrdd5..",
  ".5owrrrrrrrrrrr5555555555rrrrrrrrrrrdd5.",
  ".5orrrrooooooooooooooooooooooooorrwrdd5.",
  "5owwwworrrrrrrrrrrrrrrrrrrrrrrrrrooorrd5",
  "5rrrrrrrrrrrrrrrddddddddrrrrrrrrrrrrrrd5",
  "5rd5555555555drrrroooorrrrd5555555555dd5",
  "5r5yyo5yyo55555dddddddddd55555yyo5yyodd5",
  "5d5orr5orr55555d5wwwwww5d55555orr5orr5d5",
  "5dd5555555555ddd50yyyy05ddd5555555555dd5",
  "5rrooooooorrrrrrd555555drrrrrrroooorrdd5",
  ".5dddddddddddddddddddddddddddddddddddd5.",
  ".54444555500005555555555550000555544445.",
  ".544545..520025..........520025..545445.",
  ".555555...5555............5555...555555." };
static const char *const TURN[] = {
  "..........55555555555555555555555.......",
  ".........50wwwwwwwwwwwwwwwwwwww025......",
  "........50waaaaaawwaaaaaaaaaaaab225.....",
  "....55550waaaaaawwaaaaa555555aaab2555...",
  "...5wor55bbbbbbbaaaaaa53333335bb25rrd5..",
  "...5rrd555555555555555544444455555ddd5..",
  "...555roww55555555555554444445rrrd555...",
  "...5owwrrrr5555555555555555555rrrrrd55..",
  "..5owrrrrrroooooooooooooooooooorrrrrdd5.",
  ".5owrrrrrrrrrrr5555555555rrrrrrrrrrrd45.",
  ".5orrrroooooooooooooooooooooooorrrddrd45",
  "5owwwworrrrrrrrrrrrrrrrrrrrrrrroorrdrr45",
  "5rrrrrrrrrrrrrrddddddddrrrrrrrrrrrrddr45",
  "5rd5555555555drrroooorrrrd555555555ddr55",
  "5r5yyo5yyo5555dddddddddd55555yo5yyoddr5.",
  "5d5orr5orr5555d5wwwwww5d55555rr5orr5dd5.",
  "5dd555555555ddd50yyyy05ddd555555555dd45.",
  "5rrooooooorrrrrd555555drrrrrrroooord455.",
  "5dddddddddddddddddddddddddddddddddd55...",
  ".54444555000055555555555500005544445....",
  ".544545..5005............5005..54545....",
  ".555555...55..............55...5555....." };
static const char *const SLIDE[] = {
  "..............55555555555555555555........",
  ".............50wwwwwwwwwwwwwwwww025.......",
  "............50waaaaawwaaaaaaaaaab225......",
  "........55550waaaaawwaaaa55555aaab2555....",
  ".......5wor55bbbbbbaaaaa5333335bb25rrd5...",
  ".......5rrd55555555555555444445555ddd55...",
  "......55roww5555555555555444445rrd55rr55..",
  ".....5owwrrrr555555555555555555rrrdrdrd45.",
  "....5owrrrrrrooooooooooooooooooord5rrrd245",
  "...5owrrrrrrrrr555555555rrrrrrrrd5rrdrd345",
  "..5orrrrooooooooooooooooooorrddr5rrrdd3455",
  ".5owwworrrrrrrrrrrrrrrrrrrroorr5drrd44555.",
  "5rrrrrrrrrrrrddddddddrrrrrrrrrrdrdd5455...",
  "5rd55555555drrroooorrrrd55555555dd5445....",
  "5r5yo5yyo5555dddddddd5555yo5yyo5d54245....",
  "5d5rr5orr5555d5wwww5d5555rr5orr5d52345....",
  "5dd5555555dddd5yyyy5dddd5555555dd5445.....",
  "5rroooooorrrrrd5555drrrrrroooorrd545......",
  "5dddddddddddddddddddddddddddddd5545.......",
  ".544455500005555555555000055444455........",
  ".54445..5005..........5005..54455.........",
  ".55555...55............55...5555.........." };
static const char *const HELMET[] = {
  "....555555....",
  "..55wwbbww55..",
  ".5wwwwbbww005.",
  ".5wwwabbbww05.",
  "5wwwwabbaw0005",
  "5wwwaabbaa0005",
  "5550aabbba0555",
  "5b5555555555b5",
  "5n5111111115n5",
  ".552221122255.",
  "..5orrrrrrd5..",
  ".5rrrdrrddrd5.",
  ".555555555555." };
static const char *const DAZED[] = {
  "....555555....",
  "..55wwbbww55..",
  ".5wwwwbbww005.",
  "5wwwwaabbw0005",
  "50055555555005",
  "5b5ssssssss5b5",
  "5b5s5s55s5s5b5",
  "5n5ss5ss5ss5n5",
  ".55s5s55s5s55.",
  "..5sss55sss5..",
  "...5ss55ss5...",
  "..5r555555d5..",
  ".5rrrrddrrrd5.",
  ".555555555555." };
static const char *const DUST[] = {
  "....00000.....",
  "...0wwww00....",
  "..0ww000000...",
  "..0w000100100.",
  ".0000011110000",
  "0w001110000010",
  "00011100001112",
  ".111211111122.",
  "..222122222..." };
static const char *const SCARF0[] = {
  "........55555.........",
  ".......5orrrr55....55.",
  "......5orrdrrrw5555r5.",
  ".....5orr55drrwrrrdd5.",
  "....5orr5..55rwrdd55..",
  "...5orr5.....55555....",
  ".55orr5...............",
  "5orrr5................",
  "5rrd5.................",
  ".555.................." };
static const char *const SCARF1[] = {
  "..................5555",
  ".................5rr5.",
  "......55555....55rrd5.",
  ".....5orrrr5555rwrd5..",
  "....5orrrdrorrrrwd5...",
  "....5rr55ddrrrrwd5....",
  "..55rr5..555ddd55.....",
  ".5orr5......555.......",
  "5rrd5.................",
  ".555.................." };
static const char *const SCARF2[] = {
  "....................",
  "....................",
  "....................",
  "...............555..",
  "......555555555or55.",
  "....55orrrrrrwrrrd5.",
  "...5orrrddrrrwrd55..",
  ".55orr55..55ddd5....",
  "5rrrd5......555.....",
  ".555................" };

static const char *const COUPE[] = {
  "......55555555555......",
  ".....5wwwaaaabbbn5.....",
  "....5ba555555555nb5....",
  "...5ba5aaabnnnnn5nb5...",
  "..5bb5abbbnnnnnnn5bn5..",
  "55abb5555555555555bbn55",
  "5aaabbbbbbbbbbbbbbbbn55",
  ".5bbbnnnnnnnnnnnnnnbn5.",
  "55555555555555555555555",
  "5ryyr5rr5555555rr5ryyr5",
  "5drrd5dd50www05dd5drrd5",
  "5bbbbbbb5555555bbbbbbn5",
  ".555555555555555555555.",
  ".54445...........54445.",
  ".55555...........55555." };
static const char *const BUG[] = {
  ".......5555555.......",
  ".....55wwwwyyy55.....",
  "....5wyyyooooooy5....",
  "...5wy555555555yo5...",
  "...5y5waabbbnnn5o5...",
  "..5oy5aabbbnnnn5yo5..",
  "555yy55555555555yo555",
  "5oyyyyyyyyyyyyyyyook5",
  ".55555yykkkkkyy55555.",
  "5wyyy5yykkkkkyy5yoyo5",
  "5yrro5ooooooooo5orro5",
  "5ordd55k5www5k55drdk5",
  "550000000000000000055",
  ".5555555555555555555.",
  ".54445.........54445.",
  ".55555.........55555." };
static const char *const ESTATE[] = {
  ".....555.......555.....",
  "....5ppp5555555ppp5....",
  "....555555555555555....",
  "...5wwwwwwwwwwwww005...",
  "...50555555555555505...",
  "..5w5waabb5bbbbnnn515..",
  "555w5aaaab5bbnnnnn51555",
  "5p5w5aabbb5nnnnnnn515p5",
  "555w5555555555555551555",
  "..5w00000000000000115..",
  ".5ppppppppppppppppppp5.",
  ".5rr5ppp5555555ppp5rr5.",
  ".5dd5ppp5wwwww5ppp5dd5.",
  ".5rr5ppp5555555ppp5rr5.",
  ".500000000000000000015.",
  ".555555555555555555555.",
  "..54445.........54445..",
  "..55555.........55555.." };
static const char *const TRUCK[] = {
  ".55555555555555555555555.",
  "5wwwwwwwwwwwwwwwwwwwwww15",
  "5wr5555555555555555555r15",
  "5w50000000004000000000515",
  "5w50111111114111111112515",
  "5w50111111114111111112515",
  "5444111111114111111114445",
  "5w50111111114111111112515",
  "5w50111111114111111112515",
  "5w50111111114111111112515",
  "5w50111111114111111112515",
  "5w50111114444444111112515",
  "5444111114444444111114445",
  "5w50111111114111111112515",
  "5w50222222224222222222515",
  "5w55555555555555555555515",
  "5dyy55yy55yy55yy55yy55yd5",
  "5dy55yy55yy55yy55yy55yyd5",
  "5555555555555555555555555",
  ".5rrr555550000055555rrr5.",
  ".5ddd544454444454445ddd5.",
  ".50000000000000000000005.",
  ".544454445.....544454445.",
  ".555555555.....555555555." };

// Tail lights need their own pixels even when the whole car is nine across.
static const char *const TINY_BLUE[] = {
  "..55555..",
  ".5abnnn5.",
  "5bbbbbbn5",
  "5rr555rr5",
  "55b0w0b55",
  ".55...55." };
static const char *const TINY_GOLD[] = {
  "..55555..",
  ".5wyyyo5.",
  ".5abnnn5.",
  "5yyyyyyo5",
  "5rryoyrr5",
  "550www055",
  ".55...55." };
static const char *const TINY_PLUM[] = {
  ".5555555.",
  ".5wwww05.",
  "5wabbnn05",
  "505555505",
  "5rpppppr5",
  "5rp0w0pr5",
  ".5555555." };
static const char *const TINY_TRUCK[] = {
  "555555555",
  "5wwwwww05",
  "501141125",
  "501141125",
  "501141125",
  "501141125",
  "522242225",
  "5ry5y5yr5",
  "544444445",
  ".55...55." };

// The shoreline
static const char *const CLOUD[] = {
  "..............0000000.......................",
  "............00000000000.....................",
  "...........0000000000000....................",
  "..........000000000000000...00000...........",
  ".....00000000000000000000000000000..........",
  "...00000000000000000000000000000000.........",
  "..000000000000000000000000000000000000......",
  "00000000000000000000000000000000000000000...",
  ".....000000000000000000000000000000000000000",
  "...........0000000000....0000000000........." };
static const char *const ISLET[] = {
  "....22222.....",
  "...2111122....",
  ".22100112322..",
  "2100111233332.",
  "21112233333442",
  "32333344334442",
  ".444444444444." };
static const char *const PALMETTO[] = {
  "........555..",
  "..555..5gg45.",
  ".5ggg55g455..",
  ".5445gg45555.",
  "..55gg4gggg45",
  ".5gg4k4544545",
  "5g45k55g45..5",
  "5455k5.545...",
  "...5s5..5....",
  "...5k5.......",
  "...5s5.......",
  "...5k5.......",
  "...5s5.......",
  "...5kk5......",
  "..55555......" };
static const char *const PALM[] = {
  ".....................555555......",
  "........55555......55gggggg55....",
  "......55ggggg55...5g1gggg4gg45...",
  ".....5g1ggg44gg5.5ggg444455545...",
  "....5gg44554g4gg5gg445555...55...",
  "...5g455...554gg5g445..55555.....",
  "...545.55555.54ggg45555ggggg55...",
  "...5555ggggg554ggggggggg4ggg4g5..",
  "....5gg1gggggg4gg44444445554gg45.",
  "...5g1ggg4444gg44gggg555...545g5.",
  "..5ggg44555g4g45544g4gg55...55445",
  ".5gg4545.54gg45s54544gg445....555",
  ".5g45.5.54gg445k5ks554g4g45......",
  "5g45...5gg4455kkk5k5.5454g5......",
  "545....5g4455s5kk55..545.445.....",
  "55....5g445.5sk55.....55.545.....",
  "......5455.5skk5..........55.....",
  "......55...5k455.................",
  "...........5sk5..................",
  "..........5skk5..................",
  "..........5kk45..................",
  "..........5s555..................",
  ".........5ssk5...................",
  ".........5skk5...................",
  ".........5kk45...................",
  ".........55555...................",
  ".........5sskk5..................",
  ".........5skk45..................",
  ".........5kk445..................",
  ".........555555..................",
  ".........5sskk45.................",
  ".........5skkk45.................",
  "........5sskkk445................",
  ".......5kkkk444445...............",
  ".......55555555555..............." };
static const char *const SAIL[] = {
  ".........4........",
  "........04........",
  ".......0040.......",
  ".......w04w0......",
  "......ww04ww......",
  ".....0ww04ww0.....",
  ".....www04www0....",
  "....wwww04www0....",
  "...0wwww04wwww0...",
  "...wwwww04wwwww0..",
  "..0wwww004000000..",
  ".000000..4........",
  "4aaaaaaa4444444444",
  ".5444444444444445.",
  "...555555555555..." };
static const char *const BEACON[] = {
  ".......4.......",
  "......444......",
  ".....45554.....",
  "....4555554....",
  ".....4www4.....",
  "....34www43....",
  "....4444444....",
  ".....40124.....",
  ".....40024.....",
  ".....40a24.....",
  "....4000124....",
  "....4000424....",
  "....4333344....",
  ".4444000124....",
  "3444400041244..",
  "30000004412024." };
static const char *const CYPRESS[] = {
  "......5......",
  ".....545.....",
  ".....535.....",
  "....5g345....",
  "....5gg45....",
  "....5g345....",
  "...5g3g445...",
  "...51gg345...",
  "...5gg3345...",
  "...5g33445...",
  "..5gg343445..",
  "..51g3g3345..",
  "..5ggg33445..",
  ".5ggg334445..",
  ".5gg33g33445.",
  ".5g33gg34445.",
  ".5gggg334445.",
  "51gg333434445",
  "5gg3344334445",
  "5g3g333334445",
  "5gggg33444445",
  ".53333444445.",
  ".53444444445.",
  "..544444445..",
  "...5555555...",
  ".....545.....",
  ".....545.....",
  ".....545.....",
  "....54445....",
  "...5555555..." };
static const char *const CACTUS[] = {
  ".......o.o........",
  "......5ooo5.......",
  "......55555.......",
  ".....5123245......",
  ".....5023245......",
  ".....5123245......",
  ".....5223245......",
  ".....5123345..555.",
  ".55..5123245.51245",
  "5125.5123245.50245",
  "5125.5223245.51245",
  "5125.5123245.51245",
  "5125.5123245.52245",
  "5225.5123245522345",
  "51255512322222345.",
  "5222222232444445..",
  ".52334223245555...",
  "..5555123245......",
  ".....5123345......",
  ".....5123245......",
  ".....5123245......",
  ".....5223245......",
  ".....5123245......",
  ".....5123245......",
  "....522334445.....",
  "...55555555555...." };
static const char *const MESA[] = {
  ".............oooooooooooooo..............",
  "...........oossssssssssssssoo............",
  "...........ssssssss2222222222............",
  "............2222222223333333.............",
  "............1122222233333333.............",
  "............1112112222332333.............",
  "............1112112222332333.............",
  "............1112122222332333.............",
  "...........11122122222233333.............",
  "...........11122122222233333.............",
  "...........11222122222233333.............",
  "..........ssss222222222233333............",
  "..........2222222222223333333............",
  ".........112222222222233333333...........",
  ".........1122222222222223333333..........",
  "........111222211122222233333333.........",
  ".......11122211222222222333333333........",
  ".....111222111222222222333333333333......",
  "...11122211122222222233333333333333333...",
  "11112222122222222222222222222223333333333" };
static const char *const BUTTE[] = {
  "........ooooo...........",
  ".......osssss...........",
  ".......223333...........",
  ".......112233...........",
  ".......112233...........",
  ".......112233..ooo......",
  ".......112233..223......",
  ".......112233..223......",
  "......1112233..223......",
  "......1122233.1223......",
  "......1222333.1223......",
  "......2222333312333.....",
  ".....ss222233312233.....",
  ".....12222233332233.....",
  "....1122222333333333....",
  "...112222222333333333...",
  ".1112222222222333333333.",
  "111222222222222222233333" };
static const char *const INN[] = {
  ".................4......",
  "................444.....",
  "...............44444....",
  "..............4444444...",
  "..............3000123...",
  "..............3044123...",
  "..............3044123...",
  "......33......3000123...",
  "....44444444444444443...",
  "...4333333333333333224..",
  "..433333333333333322224.",
  ".4444444444444444444444.",
  "..00000000000000001112..",
  "..04400440044004401142..",
  "..04400440044004401142..",
  "..00000000000000001112..",
  "..01111004440111101112..",
  "..04041004440140401442..",
  "..04041004440140401442..",
  "..00000004440000001112.." };
static const char *const GRASS[] = {
  "....3...2....",
  ".2..34.3..3..",
  "..3.343..33.2",
  "...3434.3323.",
  "....343333..." };

static const char *const EXIT[] = {
  "......3333333333333......",
  ".....300000000000003.....",
  "....30000000000000003....",
  "...3000000000000000003...",
  "..300000000000000000003..",
  ".30000000000000000000003.",
  "3000000000000000000000003",
  "3000000000000000001110003",
  "3110000000000000011111103",
  "3111100000000111112222113",
  "3111111000011111122222223",
  "3222111111111112223333223",
  "3222222111111222233333333",
  "3333322222222223333433333",
  "3333333333333333344444443" };

static const char *const LIGHT[] = {
  ".....0000000000....",
  "...0055555555550...",
  "..0yyyyyyy5555550..",
  "..0ywwwwwy00005550.",
  "...0yyyyy0....0450.",
  ".....000......0450.",
  "..............0450.",
  "..............0450.",
  "..............0450.",
  "..............0450.",
  "..............0450.",
  "..............0450.",
  "..............0450.",
  "..............0450.",
  "..............0450.",
  "..............0450.",
  "..............0450.",
  "..............0450.",
  "..............0450.",
  "..............0450.",
  "..............0450.",
  "..............0450.",
  "..............0450.",
  "..............0450.",
  ".............045550",
  ".............035550",
  ".............035550",
  ".............000000" };

static const char *const CHEVRON[] = {
  ".55555555555.",
  "5wwwwwwwwww05",
  "5w55555wwww05",
  "5ww55555www05",
  "5www55555ww05",
  "5wwww55555w05",
  "5www55555ww05",
  "5ww55555www05",
  "5w55555wwww05",
  "5w00000000005",
  ".55555555555.",
  ".....505.....",
  ".....505.....",
  ".....535.....",
  ".....535.....",
  ".....555....." };
static const char *const BOOST[] = {
  "...5ww55.",
  "..5wa555.",
  ".5waa55..",
  "5waa55555",
  "5555abb55",
  "..5abn55.",
  ".5abn55..",
  "5abn55...",
  "55555...." };
static const char *const JET[] = {
  "..bbb..",
  ".baawb.",
  "bawwwab",
  "bawwwab",
  "bawwaab",
  ".bawbb.",
  ".bawab.",
  "..bab..",
  "..bab..",
  "...b..." };

enum { SEA, TUNNEL, HILLS, TOWN, DESERT, PLACES };
enum { LEG = 1440, LANE = 60, SHOULDER = 94, WAVES = 6, FOOT = 113 };

typedef struct {
  float z;
  int lane[2], car[2], count, passed, struck;
} Traffic;

typedef struct {
  int x, y, value, color, life;
} Prize;

typedef struct {
  float distance, speed, x, wheel, bend, pan;
  int clock, leg, place, fuel, turbo, brake, slide, skid, safe, stop;
  int boostTap, driftTap, grip, chain, streak, kerb, squish, gate, timer;
  int waves, pairs, serial, lastGap;
  Traffic wave[WAVES];
  Prize driftPoints, passPoints;
} Run;
static Run g;

static int foot(void) { return pk.demo ? 87 : FOOT; }
static int driverX(void) { return pk_round(96 + g.x * .50f); }

// Each knot is a little over two seconds of road. Ease into each turn.
static float bend(float d) {
  static const int8_t route[] = {
     2, 31, 10,-44,-50,  8, 56, 26,-55,-12, 50, 38,
   -34,-62,  3, 68, 54,-37,-62, 23, 61,  0,-66,-43,
    25, 73, 49,-63,-23, 66, 35,-59,-77,-12, 73, 52,
     3,-73,-41, 64, 38,-77,  4, 82, 10,-77,-45, 41,
    84,-12,-77,-22, 76, 35,-86,-39, 73, 12,-54,-28
  };
  int n = (int)(sizeof route / sizeof *route);
  float t = d / 120;
  int k = (int)t;
  t -= k;
  return .01f * pk_mix(route[k % n], route[(k+1) % n], t*t*(3-2*t));
}

static void traffic(float z) {
  Traffic *w = &g.wave[g.waves++];
  *w = (Traffic){ .z = z, .count = 1 };
  int stage = g.leg, gap = pk_range(-1, 1);
  // A pair leaves an entire lane free. Never jump the gap across two lanes.
  int pair = g.serial >= 4 && (g.serial == 4 || pk_chance(pk_minf(.76f, .20f + .13f*stage)));
  if (pair && g.pairs && gap * g.lastGap == -1) gap = 0;
  if (pair) {
    w->count = 2;
    w->lane[0] = gap == -1 ? 0 : -1;
    w->lane[1] = gap == 1 ? 0 : 1;
    g.lastGap = gap;
  } else {
    w->lane[0] = g.serial == 0 ? -1 : g.serial == 1 ? 0 : gap;
  }
  g.pairs = pair;
  w->car[0] = g.serial < 3 ? g.serial : pk_range(0, 3);
  w->car[1] = (w->car[0] + pk_range(1, 3)) % 4;
  g.serial++;
}

static void start(void) {
  g = (Run){ .clock = 60*60, .speed = .34f, .fuel = 1 };
  traffic(96);
  traffic(236);
}

static void prize(int x, int y, int value, int c) {
  g.passPoints = (Prize){ (int)pk_clamp(x, 39, 153), y, value, c, 40 };
}

static void crash(int side) {
  g.stop = 3;
  g.safe = 120;
  g.speed *= .58f;
  g.clock -= 120;
  g.turbo = g.chain = g.streak = g.slide = 0;
  int x = driverX(), y = foot();
  pk_burst(x + side*11, y-15, 18, 1.6f, GOLD, CREAM);
  pk_burst(x, y-8, 10, 1.25f, LCD5, LCD2);
  prize(x-side*28, y-42, -2, ORANGE);
  pk_sound(S_HURT);
  pk_buzz(PK_HEAVY);
}

static void pass(Traffic *w) {
  float near = 200;
  int side = 1;
  w->passed = 1;
  for (int i = 0; i < w->count; i++) {
    float dx = w->lane[i]*LANE - g.x;
    float width = w->car[i] == 3 ? 34 : 30;
    if (pk_absf(dx) < width) {
      if (!g.safe) {
        int dir = dx < 0 ? -1 : 1;
        w->struck = dir*(i+1);
        crash(dir);
      }
      return;
    }
    if (pk_absf(dx) < near) { near = pk_absf(dx); side = dx < 0 ? -1 : 1; }
  }
  if (near > 51 || pk_absf(g.x) > SHOULDER) return;
  if (g.chain < 5) g.chain++;
  g.streak = 225;
  if (g.fuel < 3) g.fuel++;
  int points = (near < 40 ? 60 : 40) * g.chain;
  pk_add(points);
  int x = driverX() + side*22, y = foot()-13;
  pk_burst(x, y, 9, 1.0f, GOLD, CREAM);
  prize(x + side*18, y-16, points, GOLD);
  g.squish = 8;
  pk_sound(g.chain >= 3 ? S_GEM : S_COIN);
  pk_buzz(PK_LIGHT);
}

static void roadStep(void) {
  int count = 0;
  for (int i = 0; i < g.waves; i++) {
    Traffic w = g.wave[i];
    // Resolve at the nose. Once alongside, clear the row even under braking.
    w.z -= w.passed ? pk_maxf(.86f,g.speed-.26f) : g.speed-.26f;
    if (!w.passed && w.z <= 12) pass(&w);
    if (w.z > -27 && w.z < 400) g.wave[count++] = w;
  }
  g.waves = count;
  if (!count) traffic(235);
  float last = g.wave[g.waves-1].z;
  if (last < 235 && g.waves < WAVES) {
    float gap = pk_maxf(85, 138 - g.leg*10 - g.serial*1.3f);
    traffic(last + gap + pk_range(-5, 12));
  }
}

static void checkpoint(void) {
  int bonus = (int)pk_maxf(6, 16-g.leg);
  g.clock += 60*bonus;
  g.place = ++g.leg % PLACES;
  g.gate = 68;
  pk_add(250);
  pk_burst(38, 24, 22, 1.9f, GOLD, CREAM);
  pk_burst(154, 24, 22, 1.9f, GOLD, CREAM);
  pk_sound(S_WIN);
  pk_buzz(PK_MEDIUM);
}

static void step(const PkPad *p) {
  if (p->pressed & PK_A) g.boostTap = 6;
  if (p->keys & PK_X) g.driftTap = 6;
  if (g.stop) { g.stop--; return; }

  pk_bits_step();
  if (g.driftPoints.life) g.driftPoints.life--;
  if (g.passPoints.life) g.passPoints.life--;
  if (g.streak && !--g.streak) g.chain = 0;
  if (g.squish) g.squish--;
  if (g.kerb) g.kerb--;
  if (g.gate) g.gate--;
  if (g.safe && --g.safe == 92) {
    g.squish = 8;
    pk_puff(driverX()-15, foot()-2, 4, LCD1);
    pk_puff(driverX()+15, foot()-2, 4, LCD1);
    pk_sound(S_BOUNCE);
    pk_buzz(PK_LIGHT);
  }
  if (g.turbo) g.turbo--;
  g.timer++;

  float steer = pk_clamp((pk_absf(p->steer)-.04f) / .62f, 0, 1);
  g.wheel += .26f * ((p->steer < 0 ? -steer : steer) - g.wheel);
  float gas = pk_clamp(p->gas / .70f, 0, 1);
  float brake = pk_clamp(p->brake / .70f, 0, 1);
  g.brake = brake > .05f;
  int off = pk_absf(g.x) > SHOULDER;
  g.bend = bend(g.distance);
  float curve = pk_absf(g.bend);

  if (g.boostTap && g.fuel && !g.turbo && !g.brake && g.safe < 105) {
    g.fuel--;
    g.turbo = 72;
    g.boostTap = 0;
    g.squish = 8;
    pk_sound(S_POWER);
    pk_buzz(PK_MEDIUM);
    pk_burst(driverX(), foot(), 12, 1.6f, AQUA, BLUE);
  }
  if (g.boostTap) g.boostTap--;

  // Allow five frames to catch a slide as the bend straightens.
  if (curve > .22f && g.bend*g.wheel > .012f) g.grip = 5;
  else if (g.grip) g.grip--;
  int drifting = g.grip && g.driftTap && !off && g.safe < 105 && g.speed > .46f;
  if (g.driftTap) g.driftTap--;
  if (drifting) {
    if (!g.slide) { pk_sound(S_WHOOSH); pk_buzz(PK_LIGHT); }
    if (++g.slide % 30 == 0) {
      int points = (int)pk_minf(50,10+g.slide/3);
      pk_add(points);
      int x = g.bend > 0 ? 16 : 176;
      g.driftPoints = (Prize){ x, foot()-16, points, CREAM, 37 };
      pk_sound(S_MOVE);
      pk_buzz(PK_LIGHT);
      pk_burst(driverX(), foot()-3, 4, .95f, CREAM, GOLD);
    }
  } else g.slide = 0;
  g.skid = (int)pk_toward(g.skid, drifting ? (g.bend > 0 ? 8 : -8) : 0, 1);
  float target = g.turbo ? 1.46f : gas * (1 - (drifting ? 0 : curve*.29f));
  if (off) target *= .43f;
  target *= 1-brake;
  g.speed = pk_toward(g.speed, target, g.speed < target ? (g.turbo ? .060f : .015f)
                                                     : .012f + brake*.034f + (off ? .016f : 0));
  float force = .88f * g.bend * (.45f + .55f*g.speed);
  g.x += (g.wheel*2.45f - force) * pk_minf(g.speed*1.6f, 1.15f);
  g.x = pk_clamp(g.x, -115, 115);
  g.pan += g.speed * g.bend * .47f;
  float prev = g.distance;
  g.distance += g.speed;
  pk_add((int)(g.distance*.125f) - (int)(prev*.125f));

  if (pk_absf(g.x) >= SHOULDER-13 && g.speed > .15f && !g.kerb) {
    g.kerb = off ? 35 : 17;
    pk_buzz(PK_LIGHT);
  }
  if ((off || g.slide) && g.speed > .12f && !(g.timer%3)) {
    pk_puff(driverX() + (g.timer%2 ? 16 : -16), foot()-3, 3, off ? LCD2 : LCD0);
  }
  roadStep();
  if (g.distance >= (g.leg+1)*LEG) checkpoint();
  if (--g.clock <= 0) { g.clock = 0; pk_over(); }
  else if (g.clock <= 600 && g.clock % 60 == 0) pk_sound(S_TICK);
}

// Watch the nearest row. Pick a side, then leave a little paint between us.
static void bot(PkPad *p) {
  p->gas = .70f;
  float aim = 0;
  for (int i = 0; i < g.waves; i++) {
    const Traffic *w = &g.wave[i];
    if (w->passed || w->z > 137) continue;
    if (w->count == 2) {
      int gap = -w->lane[0] - w->lane[1];
      aim = gap == 0 ? 0 : gap * 47;
    } else {
      int lane = w->lane[0];
      aim = lane ? lane*16 : (g.x < -3 ? -45 : g.x > 3 ? 45 : g.bend < 0 ? -45 : 45);
    }
    break;
  }
  float wheel = pk_clamp((aim-g.x)*.026f + .37f*g.bend + .035f*pk_sin(pk.frame*.052f), -.94f, .94f);
  p->steer = .62f*wheel + (wheel < 0 ? -.04f : .04f);
  if (pk_absf(g.bend) > .3f && g.speed > .62f) p->keys |= PK_X;
  if (g.fuel && !g.turbo && g.speed > .85f && pk_absf(g.bend) < .42f &&
      (pk.frame+158)%226 < 12 && pk_absf(aim-g.x) < 18) p->keys |= PK_A;
}

// All distances are measured along the road. At z = 0 the camera sees
// one pixel per road unit. The same projection anchors the art and paint.
typedef struct {
  int horizon, floor;
  float lift, pitch, turn, next;
} View;
typedef struct { float x, y, p; } Point;

static View camera(void) {
  float hill = g.distance*.012f;
  int amp = g.place == HILLS ? 8 : g.place == TUNNEL ? 2 : 5;
  int horizon = (pk.demo ? 39 : 47) + pk_round(amp*pk_sin(hill-.8f));
  return (View){ horizon, foot(), hill, pk_sin(hill), g.bend, bend(g.distance+85) };
}
static Point project(const View *v, float p) {
  float z = 46/p - 46;
  float curve = p < 1 ? (1-p)*(1-p)*(94*v->turn + 29*v->next) : 0;
  float height = (g.place == HILLS ? 22 : 14)*p*(pk_sin(v->lift + z*.012f) - v->pitch);
  return (Point){ 96 - .5f*g.x*p + curve, v->floor-(v->floor-v->horizon)*(1-p)/.94f + height, p };
}
static Point at(const View *v, float z) { return project(v, 46/(46+z)); }

static int wrap(int x, int w) { x %= w; return x < 0 ? x+w : x; }

static void bird(int x, int y, int t) {
  int a = t%4 == 0 ? 2 : t%4 == 2 ? -1 : 1;
  pk_line(x-4, y-a, x-2, y-1, LCD4);
  pk_line(x-2, y-1, x, y+1, LCD4);
  pk_line(x, y+1, x+2, y-1, LCD4);
  pk_line(x+2, y-1, x+4, y-a, LCD4);
}

static void sky(int h) {
  int scroll = pk_round(g.pan*.32f);
  pk_clear(LCD1);
  int sun = 139 - scroll/3;
  pk_disc(sun, h-17, 12, CREAM);
  pk_box(sun-14, h-11, 28, 1, LCD1);
  pk_box(sun-12, h-8, 24, 1, LCD1);
  for (int i = 0; i < 4; i++) {
    int x = wrap(12 + 68*i - scroll + g.timer/10, 264) - 29;
    int y = h - 29 + (i*17)%13;
    pk_art(PK_ART(CLOUD), x, y, i%2);
    pk_box(x-5, y+10, 19, 1, LCD0);
  }
  pk_box(0, h-6, PK_W, 9, LCD0);
  pk_box(12, h-7, 43, 1, LCD0);
  pk_box(88, h-7, 30, 1, LCD0);
}

static void coast(int h) {
  sky(h);
  int drift = pk_round(g.pan*.58f);
  int head = 34 - drift;
  // The lighthouse sits on the last spur of the cliff.
  for (int x = 0; x < PK_W; x++) {
    int d = x-head;
    int top = h-6 + d/7 + (d > 11 ? 3 : 0);
    if (x > 132-drift) top = h-2-(x-132+drift)/5;
    if (top < h) {
      pk_box(x, top, 1, h-top, LCD2);
      pk_box(x, top+2+(x/5)%3, 1, h-top, LCD3);
    }
  }
  pk_art(PK_ART(BEACON), head-8, h-21, 0);
  if (g.timer%155 < 20) pk_box(head-3, h-17, 5, 2, CREAM);
  int flock = wrap(80+g.timer/5-drift/2, 248)-20;
  bird(flock, h-18, g.timer/9);
  bird(flock+14, h-21, g.timer/9+1);
  pk_box(0, h, PK_W, 100, AQUA);
  pk_box(0, h, PK_W, 1, LCD2);
  for (int i = 0; i < 24; i++) {
    int x = wrap(i*73 - drift + g.timer/(i%3+3), 212)-10;
    int y = h + 2 + (i*11)%37;
    pk_box(x, y, 5 + i%8, 1, i%3 == 2 ? LCD2 : LCD0);
    if (i%4 == 0) pk_box(x-4, y-1, 5, 1, CREAM);
  }
  for (int i = 0; i < 2; i++) {
    int x = wrap(79 + 66*i - drift - g.timer/7, 132)-16;
    if (x > 96) continue;
    int y = h + (i ? 5 : 12) + pk_round(.65f*pk_sin(g.timer*.074f + i*2));
    pk_art_zoom(PK_ART(SAIL), x, y, i ? .65f : 1.1f, i ? PK_FLIP_X : 0);
    pk_box(x-9, y, 21, 1, CREAM);
    pk_box(x-5, y+2, 11, 1, LCD0);
    pk_box(x+4, y+1, (g.timer/8)%8+2, 1, CREAM);
  }
}

static void hills(int h) {
  sky(h);
  static const int high[] = { 7,12,8,15,19,12,7,4,10,8,6,12,17,11,9,3,7 };
  int scroll = pk_round(g.pan*.55f);
  for (int x = 0; x < PK_W; x += 2) {
    int u = wrap(x+scroll, 224), k = u/14;
    int top = h - pk_round(pk_mix(high[k],high[k+1],(u%14)/14.0f));
    pk_box(x, top, 2, 27, high[k] < high[k+1] ? LCD2 : LCD3);
    if (u%14 < 4) pk_box(x, top+4, 2, 3, LCD2);
    int y = h-5+pk_round(3*pk_sin((x+scroll*2)*.051f));
    pk_box(x, y, 2, 12, LCD1);
    pk_box(x, y+2, 2, 10, LCD2);
    pk_box(x, y+4, 2, 9, LCD3);
  }
  int village = wrap(72-scroll*2, 268)-32;
  pk_art(PK_ART(INN),village-9,h-19,0);
  pk_art_zoom(PK_ART(CYPRESS),village-13,h,.53f,0);
  pk_art_zoom(PK_ART(CYPRESS),village-19,h,.38f,0);
  pk_art_zoom(PK_ART(INN),village+110,h,.64f,0);
  pk_art_zoom(PK_ART(CYPRESS),village+122,h,.35f,0);
  pk_art_zoom(PK_ART(INN),village-158,h,.64f,0);
}

static void town(int h) {
  pk_clear(LCD5);
  for (int i = 0; i < 22; i++)
    pk_dot(wrap(i*61 - (int)(g.pan*.18f), 192), 12+i*7%19, (g.timer/12+i)%11 ? LCD2 : CREAM);
  pk_disc(44, 23, 7, CREAM);
  pk_disc(47, 21, 6, LCD5);
  static const int high[] = { 11,16,26,9,18,14,23,11,13,15,8,19,24,17,12,21 };
  for (int i = 0; i < 16; i++) {
    int x = wrap(i*14 - pk_round(g.pan*.46f), 224)-16;
    int y = h - high[i];
    pk_box(x, y, 14, high[i]+3, LCD4);
    pk_box(x+3, y-2, 7, 2, LCD4);
    if (i%3 == 0) pk_box(x+7, y-6, 1, 6, LCD3);
    pk_box(x, y, 2, high[i], LCD3);
    for (int j = 0; j < 3; j++) for (int k = 0; y+3+k*4 < h; k++)
      pk_box(x+3+j*4, y+2+k*4, 2, 2, (i+3*k+j*7)%5 < 2 ? GOLD : LCD3);
  }
  // A slow turn of the big wheel behind the waterfront.
  int u = 143 - pk_round(g.pan*.56f), v = h-17;
  pk_disc(u,v,13,LCD5);
  pk_ring(u,v,12,LCD2);
  pk_ring(u,v,10,LCD3);
  pk_line(u-6,h,u,v,LCD1);
  pk_line(u+6,h,u,v,LCD1);
  for (int i = 0; i < 8; i++) {
    float angle = g.timer*.009f + i*.7853982f;
    int x = u+pk_round(12*pk_cos(angle)), y = v+pk_round(12*pk_sin(angle));
    pk_line(u,v,x,y,LCD3);
    pk_box(x-1,y,3,2,GOLD);
    pk_dot(x,y,CREAM);
  }
  pk_disc(u,v,1,GOLD);
  for (int i = 0; i < 13; i++) {
    int x = wrap(i*18 - pk_round(g.pan*.86f), 234)-20;
    int y = h-high[(i+5)%16]/2;
    pk_box(x, y, 18, h+4-y, LCD5);
    pk_box(x, y, 16, 1, LCD2);
    for (int j = 0; j < 4; j++) pk_box(x+j*4, y+2, 2, 3, j == i%4 ? LCD4 : GOLD);
  }
}

static void desert(int h) {
  pk_clear(LCD1);
  int drift = pk_round(g.pan*.55f);
  pk_box(0,h-13,PK_W,14,LCD0);
  int sun = 125-drift/2;
  pk_disc(sun,h-12,15,CREAM);
  for (int i = 0; i < 3; i++) {
    pk_box(sun-16,h-11+i*4,32,1,LCD1);
    pk_box(26+48*i-drift,h-22-i*2,22,1,LCD0);
  }
  pk_box(0,h-2,PK_W,3,LCD2);
  for (int i = 0; i < 6; i++) {
    int x = wrap(70 + i*54 - drift, 324)-42;
    if (i%2) pk_art_zoom(PK_ART(BUTTE),x,h, i == 1 ? 1.3f : .85f,0);
    else pk_art_zoom(PK_ART(MESA),x,h,i == 2 ? .85f : 1.32f,0);
  }
}

// Road markings run in world space, including over the brow of a hill.
static void band(float mid, int y, float half, int c) {
  int left = pk_round(mid-half);
  pk_box(left,y,pk_round(mid+half)-left,1,c);
}

static void strip(float mid, int y, float p, float z) {
  int u = (int)(g.distance + z + 384);
  int dash = u%48, light = u/19%2;
  int edge = pk_round(p*127), line = 1+(int)(p*2);
  int dark = g.place == TUNNEL || g.place == TOWN;
  int x = pk_round(mid);
  switch (g.place) {
    case SEA:
      pk_box(x-edge-3, y, edge+PK_W, 1, LCD0);
      pk_box(x-edge-3, y, 4, 1, LCD4);
      pk_box(x+edge, y, PK_W, 1, LCD1);
      pk_box(x+edge+line*3, y, PK_W, 1, LCD2);
      break;
    case TUNNEL:
      band(mid, y, edge, LCD5);
      break;
    case HILLS:
      pk_box(0,y,PK_W,1,LCD2);
      for (int s = -1; s <= 1; s += 2) for (int i = 1; i <= 4; i++) {
        int left = pk_round(mid+s*(130+45*i)*p);
        pk_box(left,y,pk_round(22*p),1,LCD1);
      }
      band(mid, y, 143*p, LCD1);
      break;
    case TOWN:
      pk_box(0, y, PK_W, 1, LCD5);
      // Broken reflections beyond the seawall.
      if (y%3 && y < 76) {
        for (int i = 0; i < 8; i++) {
          int glint = wrap(25*i+3*(y%5) - pk_round(g.pan*.86f),200);
          int c = (g.timer/11+y+i)%5 || y>63 ? LCD4 : GOLD;
          pk_box(glint, y, 3+(i+y)%5, 1, c);
        }
      }
      band(mid,y,edge+3,LCD4);
      band(mid,y,edge+1,LCD2);
      band(mid,y,edge,LCD3);
      break;
    case DESERT:
      pk_box(0,y,PK_W,1,LCD0);
      if (u%52 < 9) {
        int d = pk_round(205*p);
        pk_box(0,y,x-d,1,LCD1);
        pk_box(x+d,y,PK_W,1,LCD1);
      }
      band(mid,y,edge,LCD1);
      break;
  }
  band(mid,y,106*p, dark ? LCD2 : LCD4);
  band(mid,y,103*p, light ? LCD0 : LCD5);
  band(mid,y,SHOULDER*p,LCD5);
  band(mid,y,91*p, dark ? LCD4 : LCD3);
  for (int side = -1; side <= 1; side += 2) {
    pk_box(pk_round(mid+side*88*p-line*.5f), y, line, 1, LCD0);
    if (dash < 21 && p > .135f) {
      int w = 1 + (int)(3*p);
      pk_box(pk_round(mid+side*30*p-w*.5f), y, w, 1, CREAM);
    }
    if (u%32 < 6 && !dark) {
      pk_box(x+side*pk_round(p*115)-line, y, line*2, 1, LCD2);
      pk_box(x+side*pk_round(p*147)-line, y, line*3, 1, LCD1);
    }
  }
}

static void asphalt(const View *v) {
  Point a = project(v, .06f);
  int y = pk_round(a.y);
  for (int i = 7; i <= 210 && y < PK_H; i++) {
    Point b = project(v, i*.01f);
    while (y < pk_round(b.y) && b.y > a.y) {
      float t = pk_clamp((y-a.y)/(b.y-a.y), 0, 1);
      float p = pk_mix(a.p, b.p, t);
      strip(pk_mix(a.x, b.x, t), y, p, 46/p-46);
      y++;
    }
    a = b;
  }
}

static void arch(Point a, int c) {
  int x = pk_round(a.x), y = pk_round(a.y), w = pk_round(125*a.p);
  int r = pk_round(84*a.p), t = pk_round(149*a.p);
  for (int s = -1; s <= 1; s += 2) {
    pk_line(x+s*w, y, x+s*w, y-t+w-r, c);
    pk_line(x+s*w, y-t+w-r, x+s*r, y-t, c);
  }
  pk_box(x-r,y-t,r*2,1,c);
}

// A panel fixed to the tunnel wall. The far edge is shorter and follows
// the next part of the bend, just as the two edges of the road do.
static void panel(Point a, Point b, int side, int low, int high, int c) {
  float ax = a.x+side*125*a.p, bx = b.x+side*125*b.p;
  float ay = a.y-a.p*low, by = b.y-b.p*low;
  float top = a.y-a.p*high, far = b.y-b.p*high;
  pk_tri(ax,ay,bx,by,ax,top,c);
  pk_tri(bx,far,bx,by,ax,top,c);
}

static void tunnel(const View *v) {
  pk_clear(LCD5);
  Point end = project(v, .085f);
  pk_art(PK_ART(EXIT),pk_round(end.x)-12,pk_round(end.y)-14,0);
  Point a = end;
  for (int k = 2; k <= 32; k++) {
    Point b = project(v, .05f*k);
    for (int s = -1; s <= 1; s += 2) {
      panel(a,b,s,0,36,LCD4);
      panel(a,b,s,27,32,LCD3);
      panel(a,b,s,90,100,LCD4);
      int x0 = pk_round(a.x+s*80*a.p), x1 = pk_round(b.x+s*80*b.p);
      pk_line(x0,pk_round(a.y-149*a.p),x1,pk_round(b.y-149*b.p),LCD4);
    }
    a = b;
  }
  for (int j = 9; j >= 0; j--) {
    float z = j*36 + 15 - wrap((int)g.distance,36);
    if (z < -15) continue;
    a = at(v,z);
    Point b = at(v,z+11);
    arch(a,LCD4);
    if (a.p > .27f) arch(at(v,z+2),LCD4);
    for (int s = -1; s <= 1; s += 2) {
      panel(a,b,s,8,23,LCD5);
      panel(a,b,s,46,77,BLUE);
      panel(at(v,z+2),at(v,z+9),s,50,72,CREAM);
      int x = pk_round(a.x+47*s*a.p), y = pk_round(a.y-146*a.p);
      int w = 1+(int)(13*a.p), h = 1+(int)(10*a.p);
      pk_box(x-w-1,y-1,w*2+2,h+2,LCD5);
      pk_box(x-w,y,w*2,h,AQUA);
      pk_box(x-w+1,y,w*2-2,h-1,CREAM);
    }
  }
}

static void shadow(int x, int y, int w) {
  pk_box(x-w, y-1, w*2, 2, LCD5);
  pk_box(x-w+3, y+1, w*2-6, 1, LCD5);
}

static void scenery(const View *v) {
  // Reflectors at both verges give a constant sense of speed.
  for (int j = 7; j >= 0; j--) {
    int d = ((int)g.distance + 26)/34 + j;
    float z = d*34 - g.distance + 8;
    Point a = at(v,z);
    int y = pk_round(a.y);
    for (int s = -1; s <= 1; s += 2) {
      int x = pk_round(a.x+111*s*a.p), w = 1+(int)(3*a.p);
      int h = 1+(int)(14*a.p);
      pk_box(x-w/2, y-h, w, h, LCD5);
      pk_box(x-w/2, y-h, w, h/2, LCD0);
      pk_box(x-w/2, y-h+1, w, 1+(int)a.p, LCD4);
    }
  }
  if (g.place == TUNNEL) return;
  for (int j = 9; j >= 0; j--) {
    int k = ((int)g.distance + 12)/36 + j;
    float z = k*36 + 24 - g.distance;
    Point a = at(v,z);
    int side = k%2 ? 1 : -1;
    int x = pk_round(a.x + (side < 0 ? -121 : 127)*a.p), y = pk_round(a.y);
    int flag = side < 0 ? PK_FLIP_X : 0;
    int width = pk_round(14*a.p);
    if (g.place == SEA && side < 0 && k%6) {
      pk_art_zoom(PK_ART(ISLET), a.x-146*a.p, y, a.p*1.65f, flag);
      continue;
    }
    if (x+55*a.p < 0 || x-55*a.p >= PK_W) continue;
    shadow(x,y,width);
    switch (g.place) {
      case SEA:
        if (a.p < .25f) pk_art_zoom(PK_ART(PALMETTO),x,y,a.p*4.8f,flag);
        else pk_art_zoom(PK_ART(PALM),x+side*6*a.p,y,a.p*(k%3 ? 2.3f : 1.95f),flag);
        if (side > 0) {
          pk_art_zoom(PK_ART(ISLET),x+15*a.p,y+1,a.p*(k%3 ? 1.5f : 2.4f),0);
          pk_art_zoom(PK_ART(ISLET),x+28*a.p,y+1,a.p*1.1f,PK_FLIP_X);
        }
        break;
      case HILLS:
        pk_art_zoom(PK_ART(CYPRESS),x+side*19*a.p,y,a.p*1.62f,flag);
        pk_art_zoom(PK_ART(CYPRESS),x,y,a.p*2.25f,flag);
        pk_art_zoom(PK_ART(GRASS),x-side*10*a.p,y,a.p*1.3f,flag);
        break;
      case TOWN:
        pk_art_zoom(PK_ART(LIGHT),x-side*13*a.p,y,a.p*2,flag);
        break;
      case DESERT:
        pk_art_zoom(PK_ART(CACTUS),x,y,a.p*(k%3 ? 1.85f : 2.4f),flag);
        pk_art_zoom(PK_ART(GRASS),x+side*21*a.p,y,a.p*1.4f,flag);
        pk_art_zoom(PK_ART(ISLET),x+side*12*a.p,y+1,a.p,flag);
        break;
    }
  }
  int n = ((int)g.distance + 122)/128;
  float z = n*128 + 6 - g.distance;
  float curve = bend(n*128+42);
  if (pk_absf(curve) > .34f) {
    Point a = at(v,z);
    pk_art_zoom(PK_ART(CHEVRON), a.x+(curve<0 ? 114 : -114)*a.p, a.y, a.p*1.42f, curve < 0 ? PK_FLIP_X : 0);
  }
}

static void banner(const View *v) {
  float z = (g.leg+1)*LEG - g.distance;
  if (z > 370) return;
  Point a = at(v,z);
  int x = pk_round(a.x), y = pk_round(a.y), top = pk_round(a.y-a.p*118);
  int w = pk_round(108*a.p), s = 1+(int)(6*a.p), h = pk_round(24*a.p);
  for (int dir = -1; dir <= 1; dir += 2) {
    int left = x + dir*w - s;
    pk_box(left,top,2*s,y-top,LCD5);
    pk_box(left+1,top,s,y-top,GOLD);
  }
  pk_box(x-w-s,top-2,w*2+2*s,h+4,LCD5);
  pk_box(x-w,top-1,w*2,h+2,GOLD);
  for (int i = 0; i < 24; i++)
    for (int j = 0; j < 3; j++)
      pk_box(x-w+i*w/12, top+j*h/3, (i+1)*w/12-i*w/12, (j+1)*h/3-j*h/3, (i+j)%2 ? CREAM : LCD5);
  pk_disc(x,top+h/2,h*3/4+1,LCD5);
  pk_disc(x,top+h/2,h*3/4,GOLD);
  pk_disc(x,top+h/2,h/2,CREAM);
  pk_line(x,top+1,x,top+h/2,LCD5);
  pk_line(x,top+h/2,x+h/3,top+h/2,LCD5);
}

static void rivals(const View *v) {
  for (int i = g.waves-1; i >= 0; i--) {
    const Traffic *w = &g.wave[i];
    Point a = at(v,w->z);
    for (int j = 0; j < w->count; j++) {
      int k = w->car[j];
      PkArt art = k == 0 ? PK_ART(COUPE) : k == 1 ? PK_ART(BUG) : k == 2 ? PK_ART(ESTATE) : PK_ART(TRUCK);
      float zoom = a.p * (k == 3 ? 1.59f : 1.48f);
      float width = pk_art_w(art)*zoom;
      if (width < 13) {
        art = k == 0 ? PK_ART(TINY_BLUE) : k == 1 ? PK_ART(TINY_GOLD) :
              k == 2 ? PK_ART(TINY_PLUM) : PK_ART(TINY_TRUCK);
        zoom = pk_maxf(width/9, .66f);
      }
      int x = pk_round(a.x+w->lane[j]*LANE*a.p), y = pk_round(a.y);
      if (w->struck == j+1 || w->struck == -(j+1)) {
        float t = 12-w->z;
        x += pk_round((w->struck < 0 ? -1.7f : 1.7f)*t);
        if (t < 18) y -= pk_round(4*pk_sin(t*.1745f));
      }
      int r = pk_round(width*.5f);
      if (y - art.h*zoom >= PK_H) continue;
      shadow(x, y, r+1);
      if (g.place == TUNNEL || g.place == TOWN) {
        pk_art_zoom(art, x-1, y-1, zoom, PK_FLASH(LCD0));
        pk_art_zoom(art, x+1, y-1, zoom, PK_FLASH(LCD0));
      }
      pk_art_zoom(art, x, y, zoom, 0);
      // A car directly in our path catches the light on both lamps.
      if (!w->passed && w->z < 130 && pk_absf(g.x-w->lane[j]*LANE) < (k == 3 ? 34 : 30)) {
        int h = pk_round((k == 3 ? 4 : 5)*a.p*1.5f);
        int lamp = 1+(int)(3*a.p);
        for (int s = -1; s <= 1; s += 2) {
          int u = x+s*(r-lamp-1);
          pk_box(u-lamp/2, y-h, lamp+1, 2, RED);
          pk_dot(u, y-h, GOLD);
        }
      }
    }
  }
}

static void speedLines(void) {
  for (int i = 0; i < 12; i++) {
    int r = (i*17+g.timer*4)%54 + 43;
    int x = 96+(i%2 ? r : -r), y = 49 + (i*29%80-24)*r/79;
    int w = 4+r/9;
    pk_line(x,y,x+(i%2 ? w : -w),y+(y-49)/6,i%3 ? CREAM : AQUA);
  }
}

static void dust(int tail, int y) {
  for (int i = 0; i < 4; i++) {
    int age = (g.timer+i*5)%20;
    int u = tail + (i%2 ? 1 : -1)*(14+age/2);
    pk_art_zoom(PK_ART(DUST),u,y+2+age/3,.45f + age*.04f, i%2);
  }
}

// Take the compression out of the rear deck. The tires and tailpipes
// stay planted, including on the light rim used for night driving.
static void chassis(PkArt body, int x, int base, int squash, int flags) {
  int top = base - body.h + squash;
  pk_art((PkArt){body.rows,8},x,top,flags);
  pk_art((PkArt){body.rows+8+squash,body.h-8-squash},x,top+8,flags);
  pk_art((PkArt){body.rows+body.h-2,2},x,base-1,flags);
}

static void car(void) {
  int x = driverX(), y = foot();
  float steering = g.wheel + .09f*g.skid;
  int side = steering < 0 ? -1 : 1;
  int pose = g.safe > 92 || pk_absf(steering) < .11f ? 0 : pk_absf(steering) < .52f ? 1 : 2;
  int flip = pose && side < 0 ? PK_FLIP_X : 0;
  PkArt body = pose == 0 ? PK_ART(STRAIGHT) : pose == 1 ? PK_ART(TURN) : PK_ART(SLIDE);
  int tail = x - g.skid/2;
  int dx = tail - pk_art_w(body)/2;
  int hx = tail - 5 + side*pose*2;
  int bob = g.speed > .02f && (int)(g.distance/9)%4 == 2;
  int bump = g.safe > 92 ? pk_round(9*pk_sin((120-g.safe)*.112f)) : 0;
  int squash = g.safe > 115 ? 4 : g.squish > 4 ? 2 : bob;
  int base = y-bump-1, top = base-body.h+squash;
  shadow(tail-side*pose,y,21);
  if (pk_absf(g.x) > SHOULDER && g.speed > .10f) dust(tail,y);
  if (g.skid) {
    for (int i = -1; i <= 1; i += 2) {
      int u = tail+14*i;
      pk_line(u,y,u-g.skid,y+15,LCD5);
      pk_line(u+1,y,u+1-g.skid,y+15,LCD5);
    }
  }
  if (g.turbo) {
    for (int i = -1; i <= 1; i += 2) {
      int u = tail+9*i-side*pose*2;
      int h = (g.timer/2+i)%3;
      pk_art_zoom(PK_ART(JET),u,base+7+h,1+h*.18f,0);
    }
  }
  int hy = top-6 - bump/2;
  int night = g.place == TUNNEL || g.place == TOWN;
  if (night || g.safe) {
    int c = g.safe && g.safe/9%2 ? AQUA : LCD0;
    chassis(body,dx-1,base-1,squash,flip|PK_FLASH(c));
    chassis(body,dx+1,base-1,squash,flip|PK_FLASH(c));
    pk_art(PK_ART(HELMET),hx-7,hy-1,PK_FLASH(c));
  }
  chassis(body,dx,base,squash,flip);
  if (g.brake) {
    for (int i = -1; i <= 1; i += 2)
      pk_box(tail - side*pose*2 + 13*i - 2, base-8, 5, 2, CREAM);
  }
  int wave = (g.timer/(g.speed > .6f ? 5 : 10))%4;
  if (g.safe > 88) {
    pk_art(PK_ART(DAZED),hx-7,hy-1,0);
    for (int i = 0; i < 3; i++) {
      int u = hx+pk_round(12*pk_cos(g.timer*.16f+i*2.1f));
      int v = hy-4+pk_round(3*pk_sin(g.timer*.16f+i*2.1f));
      pk_box(u-2,v,5,1,GOLD);
      pk_box(u,v-2,1,5,GOLD);
      pk_dot(u,v,CREAM);
    }
  } else pk_art(PK_ART(HELMET),hx-7,hy+(g.timer%114 < 16),0);
  PkArt scarf = wave == 0 ? PK_ART(SCARF0) : wave == 2 ? PK_ART(SCARF2) : PK_ART(SCARF1);
  int left = steering > .18f && g.safe <= 88;
  pk_art(scarf, left ? hx-pk_art_w(scarf) : hx+(g.safe > 88 ? 3 : 0),hy+2,left ? PK_FLIP_X : 0);
}

static void number(int x, int y, int value, int c) {
  char sign = value < 0 ? '-' : '+';
  int n = value < 0 ? -value : value;
  x -= n > 99 ? 12 : n > 9 ? 9 : 6;
  for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {
    if (!i && !j) continue;
    pk_sign(x+i,y+j,sign,LCD5);
    pk_num(x+6+i,y+j,n,LCD5);
  }
  pk_sign(x,y,sign,c);
  pk_num(x+6,y,n,c);
}

static void instruments(void) {
  pk_hud(0,0,(g.clock+59)/60);
  pk.charge = g.fuel / 3.f;
  pk_art(PK_ART(BOOST),32,1,0);
  pk_box(42,1,41,8,LCD5);
  for (int i = 0; i < 3; i++) {
    pk_box(43+i*13,2,12,6,i < g.fuel ? BLUE : LCD4);
    pk_box(43+i*13,2,12,2,i < g.fuel ? AQUA : LCD3);
    if (i < g.fuel) pk_box(44+i*13,2,5,1,CREAM);
  }
  int bar = (int)((g.distance - g.leg*LEG)*42/LEG);
  pk_box(89,4,45,3,LCD4);
  pk_box(90,5,bar,1,GOLD);
  pk_box(89+bar,3,3,5,LCD5);
  pk_box(90+bar,4,1,3,CREAM);
  pk_box(133,1,1,8,LCD5);
  for (int j = 0; j < 2; j++) for (int i = 0; i < 3; i++)
    pk_box(134+i*2,1+j*2,2,2,(i+j)%2 ? CREAM : LCD5);
  if (g.chain > 1) {
    pk_sign(146,2,'x',LCD4);
    pk_num(152,2,g.chain,LCD5);
  }
}

static void draw(void) {
  View v = camera();
  switch (g.place) {
    case SEA: coast(v.horizon); break;
    case TUNNEL: tunnel(&v); break;
    case HILLS: hills(v.horizon); break;
    case TOWN: town(v.horizon); break;
    case DESERT: desert(v.horizon); break;
  }
  asphalt(&v);
  scenery(&v);
  banner(&v);
  if (g.turbo) speedLines();
  rivals(&v);
  car();
  pk_bits_draw(0,0);
  const Prize *pass = &g.passPoints, *drift = &g.driftPoints;
  if (pass->life) number(pass->x,pass->y-(40-pass->life)/3,pass->value,pass->color);
  if (drift->life) number(drift->x,drift->y-(37-drift->life)/3,drift->value,drift->color);
  if (g.gate) number(18,14+g.gate/7,(int)pk_maxf(6,17-g.leg),GOLD);
  instruments();
}

const PkGame pk_coast_run = { "coast-run", "COAST RUN", "Give it gas and pass close to earn BOOST.", PK_WHEEL,
  .left = { PK_X, "DRIFT", "tire" }, .right = { PK_A, "BOOST", "boost", .33f },
  .start = start, .step = step, .draw = draw, .bot = bot };
