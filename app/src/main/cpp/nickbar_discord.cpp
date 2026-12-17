// Ponte entre o Kotlin (DiscordPresence.kt) e o Discord Social SDK.
#include <jni.h>
#include <android/log.h>
#include <cmath>
#include <cstdint>
#include <memory>
#include <string>

#define DISCORDPP_IMPLEMENTATION  // só pode aparecer em UM arquivo
#include "discordpp.h"

#define TAG "NickBarDiscord"

static std::shared_ptr<discordpp::Client> g_client;
// RunCallbacks e chamadas JNI são executados pela mesma thread.
static jlong g_updateId = 0;
static jlong g_updateResult = -1; // -1 pendente, 0 sucesso, >0 espera em ms após falha

static std::string toStd(JNIEnv *env, jstring s) {
    if (!s) return "";
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string out(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

extern "C" {

JNIEXPORT void JNICALL
Java_com_example_nickbar_DiscordPresence_nativeInit(JNIEnv *, jobject, jlong appId) {
    if (g_client) return;
    g_client = std::make_shared<discordpp::Client>();
    g_client->SetApplicationId(static_cast<uint64_t>(appId));
    __android_log_print(ANDROID_LOG_INFO, TAG, "cliente Discord criado");
}

JNIEXPORT void JNICALL
Java_com_example_nickbar_DiscordPresence_nativeReset(JNIEnv *, jobject) {
    g_updateId = 0;
    g_updateResult = -1;
    g_client.reset();
    __android_log_print(ANDROID_LOG_WARN, TAG, "cliente Discord reinicializado");
}

JNIEXPORT void JNICALL
Java_com_example_nickbar_DiscordPresence_nativeClear(JNIEnv *, jobject) {
    g_updateId = 0;
    if (g_client) {
        g_client->ClearRichPresence();   // pede pro Discord apagar a presença
        // Mantém o cliente vivo para permitir entrega assíncrona da limpeza.
        __android_log_print(ANDROID_LOG_INFO, TAG, "presença removida");
    }
}

JNIEXPORT void JNICALL
Java_com_example_nickbar_DiscordPresence_nativeRunCallbacks(JNIEnv *, jobject) {
    discordpp::RunCallbacks();
}

JNIEXPORT jlong JNICALL
Java_com_example_nickbar_DiscordPresence_nativeUpdateResult(JNIEnv *, jobject) {
    return g_updateResult;
}

JNIEXPORT void JNICALL
Java_com_example_nickbar_DiscordPresence_nativeUpdate(
        JNIEnv *env, jobject, jlong id, jstring title, jstring state, jlong startSec, jlong endSec,
        jstring imageText, jstring imageUrl, jstring imageSource) {
    g_updateId = id;
    g_updateResult = -1;
    if (!g_client) {
        g_updateResult = 2000;
        return;
    }

    discordpp::Activity activity;
    activity.SetType(discordpp::ActivityTypes::Listening);  // "Ouvindo NickBar"
    activity.SetName("NickBar");
    activity.SetDetails(toStd(env, title));
    activity.SetState(toStd(env, state));

    if (startSec > 0) {
        discordpp::ActivityTimestamps ts;
        ts.SetStart(static_cast<uint64_t>(startSec));
        if (endSec > 0) ts.SetEnd(static_cast<uint64_t>(endSec));  // com fim = barra de progresso
        activity.SetTimestamps(ts);
    }

    discordpp::ActivityAssets assets;
    const std::string cover = toStd(env, imageUrl);
    (void)imageSource; // O provedor da imagem não define o destino do clique.
    assets.SetLargeImage(cover.empty() ? "https://nickbar-dev.github.io/images/nickbar-player.png" : cover);
    assets.SetLargeUrl("https://nickbar-dev.github.io/");

    const std::string middleText = toStd(env, imageText);
    if (!middleText.empty()) {
        assets.SetLargeText(middleText);
    }

    activity.SetAssets(assets);
    g_client->UpdateRichPresence(activity, [id](const discordpp::ClientResult& result) {
        if (id != g_updateId) return;
        if (result.Successful()) {
            g_updateResult = 0;
            return;
        }
        const float retryAfter = result.RetryAfter();
        g_updateResult = retryAfter > 0 && std::isfinite(retryAfter) && retryAfter < 86'400
            ? static_cast<jlong>(std::ceil(retryAfter * 1000.0))
            : 1;
        __android_log_print(ANDROID_LOG_WARN, TAG, "falha ao atualizar a presença: %s", result.ToString().c_str());
    });
}

}  // extern "C"
