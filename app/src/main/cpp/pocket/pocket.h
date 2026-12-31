// Pocket: the small pixel games on the controller's own screen. One C core for the iPhone app, the Android app
// and the browser controller. No libc, no heap, no clock: 60 times a second a game gets the controls, moves its
// world by one step and paints a picture out of the palette below.
#ifndef POCKET_H
#define POCKET_H
#include <stdint.h>

enum { PK_W = 192, PK_H = 128,        // gamepad, wheel and flight stick: a wide screen
       PK_TALL_W = 160, PK_TALL_H = 144, // the Remote, held upright
       PK_MAX = 192 * 144, PK_FPS = 60, PK_HUD = 11 };  // the score line at the top is 11 pixels high

// ---- Colours: six tones of the LCD, light to dark, and twelve added colours that sit well on it.
// In art every pixel is one character: . clear, 0 1 2 3 4 5 the LCD tones, then the letters.
enum { LCD0, LCD1, LCD2, LCD3, LCD4, LCD5,          // '0'..'5'  (1 is the empty screen, 5 the ink)
       CREAM, RED, WINE, ORANGE, GOLD, BLUE, NAVY, AQUA, SKIN, BROWN, LEAF, PLUM, PK_COLORS,
     //'w'    'r'  'd'   'o'     'y'   'b'   'n'   'a'   's'   'k'    'g'   'p'
       PK_NONE = 255 };

// ---- Controls, as the phone gives them. Everything is 0 or centred when it is not touched.
enum { PK_UP = 1, PK_DOWN = 2, PK_LEFT = 4, PK_RIGHT = 8, PK_A = 16, PK_B = 32, PK_X = 64, PK_Y = 128,
       PK_L = 256, PK_R = 512, PK_START = 1024, PK_SELECT = 2048 };
typedef struct {
  float steer, gas, brake;      // wheel: steer -1 left .. 1 right, pedals 0 .. 1 (the gas stays where the thumb left it)
  float roll, pitch, throttle;  // flight: roll -1 left .. 1 right, pitch -1 nose down .. 1 nose up, lever 0 .. 1 (stays)
  float lx, ly, rx, ry;         // sticks, -1 .. 1, right and down are positive
  float tilt_x, tilt_y;         // Remote: how far the phone leans, -1 .. 1; a marble rolls to the right and towards the player
  float swing;                  // Remote: 0, or in the one step of a swing its strength: 0.4 soft, 1 good, 2 very hard
  uint32_t keys;                // held now. On the gamepad the left stick also holds the arrows, and the arrows move lx, ly
  uint32_t pressed, released;   // changed in this step (the core fills these)
  int32_t tap, tap_x, tap_y;    // 1 in the step in which the screen was tapped, in screen pixels
} PkPad;

// ---- A game
typedef enum { PK_GAMEPAD, PK_WHEEL, PK_FLIGHT, PK_REMOTE } PkMode;
typedef struct { uint32_t key; const char *label; const char *look; float needs; } PkKey;  // a big key beside the pedals: look "tire", "boost", "fire" or "plain". needs: the charge from which "boost" works
typedef struct {
  const char *id, *name, *how;  // "gem-rush", "GEM RUSH", one plain sentence: what to do, at most 44 letters; {A} and {B} mean these keys, the host puts in what is printed on them
  PkMode mode;
  PkKey left, right, extra;     // wheel and flight stick only; key 0: none
  void (*start)(void);          // a new round. The random numbers are already seeded.
  void (*step)(const PkPad *);  // 1/60 second
  void (*draw)(void);           // paints the whole picture; must not change the game
  void (*bot)(PkPad *);         // plays: fills in the controls for this step. Runs behind the title and in the tests
  int sticks;                   // gamepad: 1 when the game wants both sticks under the thumbs instead of arrows and four keys
} PkGame;

// ---- The running round, for the game to read and change
typedef struct { int score, best, frame, demo, w, h; float charge; } PkRound;  // frame counts steps since start; demo: the bot is playing; charge 0..1: how full BOOST is, the line on its key shows it
extern PkRound pk;
void pk_over(void);             // ends the round. The core shows the result and starts again when the player wants
#define pk_add(points) (pk.score += (points))

// ---- Paint. Everything is clipped at the edges.
typedef struct { const char *const *rows; int h; } PkArt;
#define PK_ART(name) (PkArt){ name, (int)(sizeof name / sizeof *name) }   // static const char *const name[] = {"..55..", ...}
enum { PK_FLIP_X = 1, PK_FLIP_Y = 2 };
#define PK_FLASH(color) (((color) + 1) << 8)                              // the whole shape in one colour (a hit)
void pk_clear(int c);
void pk_dot(int x, int y, int c);
void pk_box(int x, int y, int w, int h, int c);
void pk_frame(int x, int y, int w, int h, int c);
void pk_line(int x0, int y0, int x1, int y1, int c);
void pk_disc(int x, int y, int r, int c);
void pk_ring(int x, int y, int r, int c);
void pk_tri(float x0, float y0, float x1, float y1, float x2, float y2, int c);
void pk_dim(int x, int y, int w, int h);                                  // one tone darker, for shadows
int  pk_get(int x, int y);
int  pk_art_w(PkArt a);
void pk_art(PkArt a, int x, int y, int flags);                            // x, y: the top left corner
void pk_art_mid(PkArt a, float x, float y, int flags);                    // x, y: the middle
void pk_art_zoom(PkArt a, float x, float y, float zoom, int flags);       // x: the middle, y: the foot (things on a road)
void pk_art_turn(PkArt a, float x, float y, float angle, float zoom, int flags);  // round its middle, radians, clockwise
void pk_num(int x, int y, int value, int c);                              // 5 x 7 digits, 6 apart; x: the left edge
void pk_num_right(int x, int y, int value, int c);                        // x: the right edge
void pk_num_big(int x, int y, int value, int c, int zoom);                // x: the middle
void pk_sign(int x, int y, char sign, int c);                             // one of  + - x / : % ! ? . and A B X Y L R
void pk_key(int x, int y, uint32_t key, int down);                        // a small picture of a button (9 x 9; arrows, A B X Y)
void pk_key_big(int x, int y, uint32_t key, int down);                    // A, B, X or Y again, 11 x 11
void pk_hud(int hearts, int most, int seconds);                           // the score line: hearts (most 0: none), clock (-1: none), score
void pk_heart(int x, int y, int full);

// ---- Words. The picture itself has no words: the phone writes them in the player's language, in its pixel letters.
// Only these exist; a game rarely needs one, and never a sentence.
enum { PK_LEFT_EDGE, PK_MIDDLE, PK_RIGHT_EDGE };
typedef enum { W_NONE, W_PLAY, W_AGAIN, W_SCORE, W_BEST, W_NEW_BEST, W_READY, W_GO, W_NICE, W_PERFECT, W_LEVEL, W_WAVE, W_LAP, W_FINISH,
  W_TIME_UP, W_OUT, W_HOME_RUN, W_STRIKE, W_BITE, W_WAIT, W_SWING, W_PULL, W_STAGE_CLEAR, W_COMBO, W_KO, W_EASY, W_PAUSED, W_COUNT } PkWordId;
void pk_say(PkWordId id, int number, int x, int y, int size, int align, int c);  // size 8: small, 16: large. Number: what {0} in the word becomes

// ---- Sound and feel
enum { S_SELECT, S_MOVE, S_JUMP, S_COIN, S_GEM, S_HIT, S_HURT, S_BOOM, S_SHOOT, S_POWER, S_WIN, S_OVER, S_SPLASH, S_TICK, S_WHOOSH, S_BOUNCE, S_COUNT };
enum { PK_LIGHT = 1, PK_MEDIUM, PK_HEAVY };
void pk_sound(int id);
void pk_buzz(int strength);

// ---- Numbers
uint32_t pk_random(void);
int   pk_range(int low, int high);         // both ends included
int   pk_chance(float share);              // 1 in that share of the calls
float pk_unit(void);                       // 0 .. 1
float pk_sin(float a); float pk_cos(float a); float pk_atan2(float y, float x); float pk_sqrt(float v);
static inline float pk_absf(float v) { return v < 0 ? -v : v; }
static inline float pk_minf(float a, float b) { return a < b ? a : b; }
static inline float pk_maxf(float a, float b) { return a > b ? a : b; }
static inline float pk_clamp(float v, float a, float b) { return v < a ? a : v > b ? b : v; }
static inline float pk_mix(float a, float b, float t) { return a + (b - a) * t; }
static inline float pk_toward(float v, float to, float by) { return v < to ? pk_minf(v + by, to) : pk_maxf(v - by, to); }
static inline int pk_floor(float v) { int i = (int)v; return v < i ? i - 1 : i; }
static inline int pk_round(float v) { return pk_floor(v + 0.5f); }

// ---- Little bursts, shared by all games (at most 160 at once). Call pk_bits_step in step and pk_bits_draw in draw.
void pk_bits_clear(void);
void pk_burst(float x, float y, int count, float speed, int c1, int c2);  // squares flying apart and falling
void pk_puff(float x, float y, int count, int c);                         // slow dust without weight
void pk_bits_step(void);
void pk_bits_draw(float camera_x, float camera_y);

// ---- For the phone
typedef struct { int16_t id, x, y, width; uint8_t size, align, color, shade; int32_t number; } PkWordAt;
typedef enum { PK_SHELF, PK_PLAY, PK_RESULT, PK_PAUSED } PkPhase;
void pk_boot(int mode, uint32_t seed);     // the shelf of this controller's games, the first one playing itself
PkPad *pk_pad(void);                       // fill in, then pk_tick
void pk_tick(void);                        // one step of 1/60 second, and the picture
const uint8_t *pk_pixels(void);            // pk_width x pk_height palette numbers
const uint32_t *pk_rgba(void);             // the same picture as RGBA bytes
int pk_width(void); int pk_height(void);
int pk_phase(void); int pk_choice(void);   // which game of this controller
int pk_count(void);
void pk_choose(int index); void pk_begin(void); void pk_leave(void);  // leave: from a round back to the shelf
void pk_pause(void);                       // a running round waits (START does the same); any key, START or a tap goes on
void pk_shapes(int on);                    // 1: the player's keys show shapes, so pk_key draws cross, circle, square and triangle
void pk_button(int index, uint32_t rgb);   // the cap colour (0xRRGGBB) of the phone's key 0 A, 1 B, 2 X or 3 Y: pk_key wears the nearest of ours
int pk_wants_sticks(void);                 // the chosen game wants both sticks
int pk_words(void); const PkWordAt *pk_word_at(int index);
const char *pk_word(int id);               // English; ids from 1000 on: 1000 + 4 * game + 0 name, 1 how, 2 left key, 3 right key
const char *pk_game_id(int index); const char *pk_game_name(int index); const char *pk_game_how(int index);
int pk_key_code(int which); const char *pk_key_label(int which); const char *pk_key_look(int which);  // 0 left, 1 right, 2 extra
float pk_key_needs(int which); float pk_charge(void);  // the charge from which the key works, and the charge now, both 0..1
int pk_best(int index); void pk_set_best(int index, int best); int pk_score(void);  // the points of the round that is on or has just ended
int pk_next_sound(void); int pk_next_buzz(void);                      // -1 and 0: nothing more in this step
int pk_sound_render(int id, float *out, int most, int rate);          // samples of one sound, -1 .. 1; returns how many
#endif
