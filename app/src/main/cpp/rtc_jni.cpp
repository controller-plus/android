// JNI bridge from the app's PeerLink (Kotlin) to libdatachannel's C API.
// libdatachannel calls back on its own threads; every callback is forwarded as
// RtcNative.event(id, kind, bytes) and the Kotlin side hops to the main thread.
// Payloads cross as byte arrays (never modified-UTF-8 strings) so any text is safe.
#include <jni.h>
#include <pthread.h>
#include <cstring>
#include <string>
#include <vector>

#include "rtc/rtc.h"

namespace {

JavaVM *g_vm = nullptr;
jclass g_bridge = nullptr;
jmethodID g_event = nullptr;
pthread_key_t g_key;

enum Kind {
  kDescription = 1,  // "type\nsdp"
  kCandidate = 2,    // "mid\ncandidate"
  kState = 3,        // one byte: rtcState
  kOpen = 4,
  kClosed = 5,
  kBinary = 6,       // message bytes
  kText = 7,         // message text (UTF-8)
};

void detach(void *) {
  if (g_vm) g_vm->DetachCurrentThread();
}

JNIEnv *attached() {
  JNIEnv *env = nullptr;
  if (g_vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) == JNI_OK) return env;
  JavaVMAttachArgs args{JNI_VERSION_1_6, const_cast<char *>("rtc"), nullptr};
  if (g_vm->AttachCurrentThreadAsDaemon(&env, &args) != JNI_OK) return nullptr;
  // Detach automatically when libdatachannel's thread exits.
  pthread_setspecific(g_key, env);
  return env;
}

void emit(int id, int kind, const void *data, size_t size) {
  if (!g_vm || !g_bridge || !g_event) return;
  JNIEnv *env = attached();
  if (!env) return;
  jbyteArray bytes = nullptr;
  if (data) {
    bytes = env->NewByteArray(static_cast<jsize>(size));
    if (!bytes) {
      env->ExceptionClear();
      return;
    }
    env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(size), static_cast<const jbyte *>(data));
  }
  env->CallStaticVoidMethod(g_bridge, g_event, static_cast<jint>(id), static_cast<jint>(kind), bytes);
  if (env->ExceptionCheck()) env->ExceptionClear();
  if (bytes) env->DeleteLocalRef(bytes);
}

void emitPair(int id, int kind, const char *a, const char *b) {
  std::string s = std::string(a ? a : "") + "\n" + (b ? b : "");
  emit(id, kind, s.data(), s.size());
}

std::string str(JNIEnv *env, jstring value) {
  if (!value) return {};
  const char *chars = env->GetStringUTFChars(value, nullptr);
  std::string out = chars ? chars : "";
  if (chars) env->ReleaseStringUTFChars(value, chars);
  return out;
}

void RTC_API onDescription(int pc, const char *sdp, const char *type, void *) { emitPair(pc, kDescription, type, sdp); }
void RTC_API onCandidate(int pc, const char *cand, const char *mid, void *) { emitPair(pc, kCandidate, mid, cand); }
void RTC_API onState(int pc, rtcState state, void *) {
  unsigned char s = static_cast<unsigned char>(state);
  emit(pc, kState, &s, 1);
}
void RTC_API onOpen(int id, void *) { emit(id, kOpen, nullptr, 0); }
void RTC_API onClosed(int id, void *) { emit(id, kClosed, nullptr, 0); }
void RTC_API onMessage(int id, const char *message, int size, void *) {
  if (!message) return;
  // size < 0 marks a null-terminated string.
  if (size >= 0) emit(id, kBinary, message, static_cast<size_t>(size));
  else emit(id, kText, message, std::strlen(message));
}

}  // namespace

extern "C" {

JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *) {
  g_vm = vm;
  JNIEnv *env = nullptr;
  if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
  pthread_key_create(&g_key, detach);
  jclass local = env->FindClass("controller/plus/RtcNative");
  if (!local) return JNI_ERR;
  g_bridge = static_cast<jclass>(env->NewGlobalRef(local));
  env->DeleteLocalRef(local);
  g_event = env->GetStaticMethodID(g_bridge, "event", "(II[B)V");
  if (!g_event) return JNI_ERR;
  rtcPreload();
  return JNI_VERSION_1_6;
}

static void RTC_API logLine(rtcLogLevel, const char *message) {
  if (message) emit(0, 99, message, std::strlen(message));
}

JNIEXPORT void JNICALL Java_controller_plus_RtcNative_log(JNIEnv *, jclass, jboolean on) {
  rtcInitLogger(on ? RTC_LOG_DEBUG : RTC_LOG_NONE, on ? logLine : nullptr);
}

// Returns {pc, input, control}, or null. Channels are pre-negotiated: 0 "input" (unordered, no
// retransmits) and 1 "control" (reliable).
JNIEXPORT jintArray JNICALL Java_controller_plus_RtcNative_create(JNIEnv *env, jclass, jobjectArray urls) {
  std::vector<std::string> servers;
  jsize count = urls ? env->GetArrayLength(urls) : 0;
  for (jsize i = 0; i < count && i < 12; i++) {
    auto item = static_cast<jstring>(env->GetObjectArrayElement(urls, i));
    servers.push_back(str(env, item));
    env->DeleteLocalRef(item);
  }
  std::vector<const char *> pointers;
  for (auto &s : servers) pointers.push_back(s.c_str());
  rtcConfiguration config;
  std::memset(&config, 0, sizeof(config));
  config.iceServers = pointers.empty() ? nullptr : pointers.data();
  config.iceServersCount = static_cast<int>(pointers.size());
  config.disableAutoNegotiation = true;
  int pc = rtcCreatePeerConnection(&config);
  if (pc < 0) return nullptr;
  rtcSetLocalDescriptionCallback(pc, onDescription);
  rtcSetLocalCandidateCallback(pc, onCandidate);
  rtcSetStateChangeCallback(pc, onState);

  rtcDataChannelInit inputInit;
  std::memset(&inputInit, 0, sizeof(inputInit));
  inputInit.reliability.unordered = true;
  inputInit.reliability.unreliable = true;
  inputInit.reliability.maxRetransmits = 0;
  inputInit.negotiated = true;
  inputInit.manualStream = true;
  inputInit.stream = 0;
  int input = rtcCreateDataChannelEx(pc, "input", &inputInit);

  rtcDataChannelInit controlInit;
  std::memset(&controlInit, 0, sizeof(controlInit));
  controlInit.negotiated = true;
  controlInit.manualStream = true;
  controlInit.stream = 1;
  int control = rtcCreateDataChannelEx(pc, "control", &controlInit);

  for (int channel : {input, control}) {
    if (channel < 0) continue;
    rtcSetOpenCallback(channel, onOpen);
    rtcSetClosedCallback(channel, onClosed);
    rtcSetMessageCallback(channel, onMessage);
  }
  jint ids[3] = {pc, input, control};
  jintArray out = env->NewIntArray(3);
  if (out) env->SetIntArrayRegion(out, 0, 3, ids);
  return out;
}

JNIEXPORT void JNICALL Java_controller_plus_RtcNative_setLocalDescription(JNIEnv *env, jclass, jint pc, jstring type) {
  rtcSetLocalDescription(pc, str(env, type).c_str());
}

JNIEXPORT void JNICALL Java_controller_plus_RtcNative_setRemoteDescription(JNIEnv *env, jclass, jint pc, jstring sdp, jstring type) {
  rtcSetRemoteDescription(pc, str(env, sdp).c_str(), str(env, type).c_str());
}

JNIEXPORT void JNICALL Java_controller_plus_RtcNative_addRemoteCandidate(JNIEnv *env, jclass, jint pc, jstring candidate, jstring mid) {
  rtcAddRemoteCandidate(pc, str(env, candidate).c_str(), str(env, mid).c_str());
}

JNIEXPORT jint JNICALL Java_controller_plus_RtcNative_send(JNIEnv *env, jclass, jint channel, jbyteArray data) {
  if (!data) return -1;
  jsize size = env->GetArrayLength(data);
  std::vector<char> buffer(static_cast<size_t>(size));
  env->GetByteArrayRegion(data, 0, size, reinterpret_cast<jbyte *>(buffer.data()));
  return rtcSendMessage(channel, buffer.data(), size);
}

// "local\nremote" candidate lines of the selected pair, or null.
JNIEXPORT jstring JNICALL Java_controller_plus_RtcNative_selectedPair(JNIEnv *env, jclass, jint pc) {
  char local[256] = {0}, remote[256] = {0};
  if (rtcGetSelectedCandidatePair(pc, local, sizeof(local), remote, sizeof(remote)) < 0) return nullptr;
  std::string out = std::string(local) + "\n" + remote;
  // Candidate lines are ASCII.
  return env->NewStringUTF(out.c_str());
}

JNIEXPORT void JNICALL Java_controller_plus_RtcNative_delete(JNIEnv *, jclass, jint pc, jint input, jint control) {
  if (input >= 0) rtcDelete(input);
  if (control >= 0) rtcDelete(control);
  if (pc >= 0) rtcDeletePeerConnection(pc);
}

}  // extern "C"
