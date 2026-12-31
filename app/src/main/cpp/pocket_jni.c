#include <jni.h>
#include <stddef.h>
#include <string.h>
#include "pocket/pocket.h"

#define JNI(type, name) JNIEXPORT type JNICALL Java_controller_plus_Pocket_##name(JNIEnv *env, jobject self
#define GET(name, value) JNI(jint, name)) { return (value); }
#define TEXT(name, value) JNI(jstring, name), jint index) { return (*env)->NewStringUTF(env, (value)); }

// The two buffers refer to the core's static storage. Check the Kotlin offsets on both ABIs.
_Static_assert(offsetof(PkPad, keys) == 52 && offsetof(PkPad, tap) == 64 && sizeof(PkPad) == 76, "PkPad layout");
_Static_assert(offsetof(PkWordAt, number) == 12 && sizeof(PkWordAt) == 16, "PkWordAt layout");
static PkWordAt captions[32];

JNI(jint, boot), jint mode, jint seed) {
  memset(pk_pad(), 0, sizeof(PkPad));
  pk_boot(mode, seed);
  return pk_count();
}
JNI(jobject, pad)) { return (*env)->NewDirectByteBuffer(env, pk_pad(), sizeof(PkPad)); }
JNI(jobject, picture)) { return (*env)->NewDirectByteBuffer(env, (void *)pk_rgba(), pk_width() * pk_height() * 4); }
JNI(jobject, captions)) { return (*env)->NewDirectByteBuffer(env, captions, sizeof(captions)); }
JNI(jint, render)) {
  pk_rgba();
  int n = pk_words();
  if (n > 32) n = 32;
  for (int i = 0; i < n; ++i) captions[i] = *pk_word_at(i);
  return n;
}
GET(width, pk_width())
GET(height, pk_height())
GET(choice, pk_choice())
GET(sticks, pk_wants_sticks())
GET(score, pk_score())
GET(best, pk_best(pk_choice()))
GET(nextSound, pk_next_sound())
GET(nextBuzz, pk_next_buzz())
TEXT(word, pk_word(index))
TEXT(gameId, pk_game_id(index))
TEXT(keyLabel, pk_key_label(index))
TEXT(keyLook, pk_key_look(index))
JNI(jint, keyCode), jint which) { return pk_key_code(which); }
JNI(jfloat, keyNeeds), jint which) { return pk_key_needs(which); }
JNI(jfloat, charge)) { return pk_charge(); }
JNI(void, setBest), jint index, jint score) { pk_set_best(index, score); }
JNI(void, shapes), jboolean on) { pk_shapes(on); }
JNI(void, button), jint index, jint rgb) { pk_button(index, (uint32_t)rgb); }
JNI(void, leave)) { pk_leave(); }
JNI(jint, tick)) { pk_tick(); return pk_phase(); }

// Debug captures use the selected game's own player, including its actual input timing.
#ifndef NDEBUG
extern const PkGame *const pk_catalog[];
extern const int pk_catalog_count;
JNI(void, choose), jint index) { pk_choose(index); }
JNI(void, begin)) { pk_begin(); }
JNI(void, over)) { pk_over(); }
JNI(void, bot)) {
  const char *id = pk_game_id(pk_choice());
  for (int i = 0; i < pk_catalog_count; ++i) {
    const PkGame *game = pk_catalog[i];
    if (strcmp(game->id, id) == 0) {
      *pk_pad() = (PkPad){0};
      game->bot(pk_pad());
      return;
    }
  }
}
#endif

GET(soundCount, S_COUNT)
JNI(jint, sound), jint id, jobject samples, jint rate) {
  return pk_sound_render(id, (*env)->GetDirectBufferAddress(env, samples),
                         (*env)->GetDirectBufferCapacity(env, samples) / sizeof(float), rate);
}
