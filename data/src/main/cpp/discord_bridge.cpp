#define DISCORDPP_IMPLEMENTATION
#include <discordpp.h>
#include <jni.h>

#include <cstdint>
#include <cstdlib>
#include <memory>
#include <mutex>
#include <queue>
#include <string>
#include <utility>

namespace {
std::shared_ptr<discordpp::Client> client;
std::queue<std::string> results;
std::mutex resultsMutex;
uint64_t sessionGeneration = 0;
uint64_t applicationId = 0;
bool linking = false;
bool refreshInFlight = false;
bool authRecoveryAttempted = false;
bool tokenUpdateInFlight = false;
std::string refreshToken;
std::string pendingAccessToken;
std::string pendingRefreshToken;
int32_t pendingExpiresIn = 0;

void pushResult(const std::string& value) {
    std::lock_guard<std::mutex> lock(resultsMutex);
    results.push(value);
}

std::string javaString(JNIEnv* env, jstring value) {
    if (!value) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string result = chars ? chars : "";
    if (chars) env->ReleaseStringUTFChars(value, chars);
    return result;
}

bool current(uint64_t generation) {
    return client && linking && generation == sessionGeneration;
}

bool transientFailure(const discordpp::ClientResult& result) {
    const auto type = result.Type();
    const auto status = static_cast<int>(result.Status());
    return result.Retryable() || type == discordpp::ErrorType::NetworkError ||
           type == discordpp::ErrorType::ClientNotReady || type == discordpp::ErrorType::Disabled ||
           status == 429 || status >= 500;
}

bool rejectedRefresh(const discordpp::ClientResult& result) {
    if (transientFailure(result)) return false;
    const auto status = static_cast<int>(result.Status());
    return result.Type() == discordpp::ErrorType::AuthorizationFailed ||
           result.Type() == discordpp::ErrorType::ValidationError ||
           status == 400 || status == 401 || status == 403 ||
           result.ResponseBody().find("invalid_grant") != std::string::npos;
}

void refreshLinkedToken(uint64_t generation);

void recoverAuthentication(uint64_t generation) {
    if (!current(generation) || refreshInFlight) return;
    if (authRecoveryAttempted || refreshToken.empty()) {
        pushResult("AUTH_FATAL:Your Discord session was rejected. Sign in again.");
        linking = false;
        return;
    }
    authRecoveryAttempted = true;
    refreshLinkedToken(generation);
}

void queueLinkedAvatar(uint64_t generation) {
    if (!current(generation)) return;
    auto user = client->GetCurrentUserV2();
    if (!user) return;
    const auto url = user->AvatarUrl(discordpp::UserHandle::AvatarType::Png,
                                     discordpp::UserHandle::AvatarType::Png);
    if (!url.empty()) pushResult("AUTH_AVATAR:" + url);
}

void updateLinkedToken(uint64_t generation, const std::string& token) {
    if (!current(generation)) return;
    tokenUpdateInFlight = true;
    client->FetchCurrentUser(discordpp::AuthorizationTokenType::Bearer, token,
        [generation](discordpp::ClientResult result, uint64_t id, std::string name) {
            if (current(generation) && result.Successful() && !name.empty()) {
                pushResult("AUTH_USER:" + std::to_string(id) + ":" + name);
            }
        });
    client->UpdateToken(discordpp::AuthorizationTokenType::Bearer, token,
        [generation](discordpp::ClientResult result) {
            if (!current(generation)) return;
            tokenUpdateInFlight = false;
            if (!result.Successful()) {
                if (transientFailure(result)) {
                    pushResult("AUTH_ERROR:Could not connect to Discord. Try again.");
                } else {
                    recoverAuthentication(generation);
                }
                return;
            }
            if (client->GetStatus() == discordpp::Client::Status::Disconnected) {
                client->Connect();
            } else if (client->GetStatus() == discordpp::Client::Status::Ready) {
                pushResult("AUTH_READY");
                queueLinkedAvatar(generation);
            }
        });
}

void acceptTokens(uint64_t generation, discordpp::ClientResult result, std::string access,
                  std::string refresh, discordpp::AuthorizationTokenType, int32_t expiresIn,
                  std::string, bool isRefresh) {
    if (!current(generation)) return;
    if (!result.Successful() || access.empty() || refresh.empty() || expiresIn <= 0) {
        if (isRefresh && !result.Successful() && rejectedRefresh(result)) {
            pushResult("AUTH_FATAL:Your Discord session expired or was revoked. Sign in again.");
            linking = false;
        } else {
            pushResult("AUTH_ERROR:Discord could not finish account linking. Check your connection and try again.");
        }
        return;
    }
    refreshToken = refresh;
    pendingAccessToken = access;
    pendingRefreshToken = refresh;
    pendingExpiresIn = expiresIn;
    pushResult("AUTH_TOKENS");
    updateLinkedToken(generation, access);
}

void refreshLinkedToken(uint64_t generation) {
    if (!current(generation) || refreshInFlight) return;
    if (refreshToken.empty()) {
        pushResult("AUTH_FATAL:Your Discord session is incomplete. Sign in again.");
        linking = false;
        return;
    }
    refreshInFlight = true;
    client->RefreshToken(applicationId, refreshToken,
        [generation](discordpp::ClientResult result, std::string access, std::string refresh,
                     discordpp::AuthorizationTokenType type, int32_t expiresIn, std::string scopes) {
            if (!current(generation)) return;
            refreshInFlight = false;
            acceptTokens(generation, result, std::move(access), std::move(refresh), type,
                         expiresIn, std::move(scopes), true);
        });
}

void prepareLinkedClient(uint64_t generation) {
    linking = true;
    {
        std::lock_guard<std::mutex> lock(resultsMutex);
        pendingAccessToken.clear();
        pendingRefreshToken.clear();
        pendingExpiresIn = 0;
        while (!results.empty()) results.pop();
    }
    client->SetStatusChangedCallback(
        [generation](discordpp::Client::Status status, discordpp::Client::Error error, int32_t detail) {
            if (!current(generation)) return;
            if (status == discordpp::Client::Status::Ready) {
                if (refreshInFlight || tokenUpdateInFlight) return;
                authRecoveryAttempted = false;
                pushResult("AUTH_READY");
                queueLinkedAvatar(generation);
            } else if (status == discordpp::Client::Status::Disconnected &&
                       (detail == 4003 || detail == 4004)) {
                recoverAuthentication(generation);
            } else if (status == discordpp::Client::Status::Disconnected &&
                       !refreshInFlight && !tokenUpdateInFlight &&
                       (detail != 0 || error != discordpp::Client::Error::None)) {
                pushResult("AUTH_ERROR:Discord SDK disconnected (code " + std::to_string(detail) + ").");
            } else if (status == discordpp::Client::Status::Reconnecting) {
                pushResult("AUTH_RECONNECTING");
            }
        });
    client->SetTokenExpirationCallback([generation]() { refreshLinkedToken(generation); });
    client->SetUserUpdatedCallback([generation](uint64_t userId) {
        if (!current(generation)) return;
        auto user = client->GetCurrentUserV2();
        if (user && user->Id() == userId) queueLinkedAvatar(generation);
    });
}

std::string text(JNIEnv* env, jobjectArray values, int index) {
    if (!values || index < 0 || index >= env->GetArrayLength(values)) return {};
    auto value = static_cast<jstring>(env->GetObjectArrayElement(values, index));
    if (!value) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string result = chars ? chars : "";
    if (chars) env->ReleaseStringUTFChars(value, chars);
    env->DeleteLocalRef(value);
    return result;
}

int intValue(const std::string& value, int fallback = 0) {
    if (value.empty()) return fallback;
    char* end = nullptr;
    const long parsed = std::strtol(value.c_str(), &end, 10);
    if (end == value.c_str()) return fallback;
    return static_cast<int>(parsed);
}

discordpp::StatusType statusType(const std::string& value) {
    if (value == "idle") return discordpp::StatusType::Idle;
    if (value == "dnd") return discordpp::StatusType::Dnd;
    if (value == "invisible") return discordpp::StatusType::Invisible;
    if (value == "offline") return discordpp::StatusType::Offline;
    if (value == "streaming") return discordpp::StatusType::Streaming;
    return discordpp::StatusType::Online;
}

discordpp::ActivityGamePlatforms platformMask(const std::string& value) {
    if (value == "desktop" || value == "pc") return discordpp::ActivityGamePlatforms::Desktop;
    if (value == "xbox") return discordpp::ActivityGamePlatforms::Xbox;
    if (value == "samsung") return discordpp::ActivityGamePlatforms::Samsung;
    if (value == "ios" || value == "iphone") return discordpp::ActivityGamePlatforms::IOS;
    if (value == "embedded") return discordpp::ActivityGamePlatforms::Embedded;
    if (value == "ps4" || value == "playstation") return discordpp::ActivityGamePlatforms::PS4;
    if (value == "ps5") return discordpp::ActivityGamePlatforms::PS5;
    if (value == "android") return discordpp::ActivityGamePlatforms::Android;
    return discordpp::ActivityGamePlatforms::Android;
}
} // namespace

extern "C" JNIEXPORT void JNICALL
Java_com_my_kizzy_data_discord_DiscordSocialSdk_nativeStart(
    JNIEnv*, jobject, jlong appId) {
    if (client) return;
    client = std::make_shared<discordpp::Client>();
    applicationId = static_cast<uint64_t>(appId);
    client->SetApplicationId(applicationId);
}

extern "C" JNIEXPORT void JNICALL
Java_com_my_kizzy_data_discord_DiscordSocialSdk_nativeExchangeToken(
    JNIEnv* env, jobject, jstring codeValue, jstring verifierValue, jstring redirectValue) {
    if (!client) return;
    const auto generation = ++sessionGeneration;
    refreshInFlight = false;
    tokenUpdateInFlight = false;
    authRecoveryAttempted = false;
    refreshToken.clear();
    client->ClearRichPresence();
    prepareLinkedClient(generation);
    const auto code = javaString(env, codeValue);
    const auto verifier = javaString(env, verifierValue);
    const auto redirect = javaString(env, redirectValue);
    if (code.empty() || verifier.empty() || redirect.empty()) {
        pushResult("AUTH_ERROR:Discord authorization did not return a usable code.");
        return;
    }
    client->GetToken(applicationId, code, verifier, redirect,
        [generation](discordpp::ClientResult result, std::string access, std::string refresh,
                     discordpp::AuthorizationTokenType type, int32_t expiresIn, std::string scopes) {
            acceptTokens(generation, result, std::move(access), std::move(refresh), type,
                         expiresIn, std::move(scopes), false);
        });
}

extern "C" JNIEXPORT void JNICALL
Java_com_my_kizzy_data_discord_DiscordSocialSdk_nativeResumeLink(
    JNIEnv* env, jobject, jstring accessValue, jstring refreshValue, jboolean shouldRefresh) {
    if (!client) return;
    const auto generation = ++sessionGeneration;
    refreshInFlight = false;
    tokenUpdateInFlight = false;
    authRecoveryAttempted = false;
    prepareLinkedClient(generation);
    refreshToken = javaString(env, refreshValue);
    if (shouldRefresh) {
        refreshLinkedToken(generation);
    } else {
        updateLinkedToken(generation, javaString(env, accessValue));
    }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_my_kizzy_data_discord_DiscordSocialSdk_nativeTakeAccountTokens(
    JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(resultsMutex);
    if (pendingAccessToken.empty()) return nullptr;
    auto result = env->NewObjectArray(3, env->FindClass("java/lang/String"), nullptr);
    env->SetObjectArrayElement(result, 0, env->NewStringUTF(pendingAccessToken.c_str()));
    env->SetObjectArrayElement(result, 1, env->NewStringUTF(pendingRefreshToken.c_str()));
    env->SetObjectArrayElement(result, 2, env->NewStringUTF(std::to_string(pendingExpiresIn).c_str()));
    pendingAccessToken.clear();
    pendingRefreshToken.clear();
    pendingExpiresIn = 0;
    return result;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_my_kizzy_data_discord_DiscordSocialSdk_nativePresenceScopes(
    JNIEnv* env, jobject) {
    const auto scopes = discordpp::Client::GetDefaultPresenceScopes();
    return env->NewStringUTF(scopes.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_my_kizzy_data_discord_DiscordSocialSdk_nativeUpdate(
    JNIEnv* env, jobject, jobjectArray values, jlong start, jlong end, jlong requestId) {
    if (!client) return;
    discordpp::Activity activity;
    const auto type = intValue(text(env, values, 16), 0);
    activity.SetType(static_cast<discordpp::ActivityTypes>(type >= 0 && type <= 6 ? type : 0));
    activity.SetName(text(env, values, 0));
    const auto details = text(env, values, 1);
    if (!details.empty()) activity.SetDetails(details);
    const auto state = text(env, values, 2);
    if (!state.empty()) activity.SetState(state);

    discordpp::ActivityAssets assets;
    const auto largeImage = text(env, values, 3);
    const auto largeText = text(env, values, 4);
    const auto smallImage = text(env, values, 5);
    const auto smallText = text(env, values, 6);
    if (!largeImage.empty()) assets.SetLargeImage(largeImage);
    if (!largeText.empty()) assets.SetLargeText(largeText);
    if (!smallImage.empty()) assets.SetSmallImage(smallImage);
    if (!smallText.empty()) assets.SetSmallText(smallText);
    activity.SetAssets(assets);

    if (start > 0 || end > 0) {
        discordpp::ActivityTimestamps timestamps;
        if (start > 0) timestamps.SetStart(static_cast<uint64_t>(start));
        if (end > 0) timestamps.SetEnd(static_cast<uint64_t>(end));
        activity.SetTimestamps(timestamps);
    }

    for (int i = 7; i < 11; i += 2) {
        const auto label = text(env, values, i);
        const auto url = text(env, values, i + 1);
        if (!label.empty() && !url.empty()) {
            discordpp::ActivityButton button;
            button.SetLabel(label);
            button.SetUrl(url);
            activity.AddButton(button);
        }
    }

    const auto partyCurrent = intValue(text(env, values, 11), 0);
    const auto partyMax = intValue(text(env, values, 12), 0);
    if (partyCurrent > 0 && partyMax >= 0) {
        discordpp::ActivityParty party;
        party.SetId("kizzy");
        party.SetCurrentSize(partyCurrent);
        party.SetMaxSize(partyMax);
        activity.SetParty(party);
    }

    activity.SetSupportedPlatforms(platformMask(text(env, values, 14)));
    // The SDK associates presence with the authenticated application, not an
    // arbitrary Activity::ApplicationId supplied by the caller.

    const auto status = text(env, values, 13);
    if (!status.empty()) {
        client->SetOnlineStatus(statusType(status), [](discordpp::ClientResult) {});
    }

    client->UpdateRichPresence(activity, [requestId](discordpp::ClientResult result) {
        pushResult(std::to_string(requestId) + ":" +
                   (result.Successful() ? "OK" : result.Error()));
    });
}

extern "C" JNIEXPORT void JNICALL
Java_com_my_kizzy_data_discord_DiscordSocialSdk_nativeClear(JNIEnv*, jobject) {
    if (client) client->ClearRichPresence();
}

extern "C" JNIEXPORT void JNICALL
Java_com_my_kizzy_data_discord_DiscordSocialSdk_nativeStop(JNIEnv*, jobject) {
    ++sessionGeneration;
    linking = false;
    refreshInFlight = false;
    tokenUpdateInFlight = false;
    authRecoveryAttempted = false;
    if (client) client->ClearRichPresence();
    client.reset();
    refreshToken.clear();
    {
        std::lock_guard<std::mutex> lock(resultsMutex);
        pendingAccessToken.clear();
        pendingRefreshToken.clear();
        pendingExpiresIn = 0;
        while (!results.empty()) results.pop();
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_my_kizzy_data_discord_DiscordSocialSdk_nativePoll(JNIEnv* env, jobject) {
    discordpp::RunCallbacks();
    std::lock_guard<std::mutex> lock(resultsMutex);
    if (results.empty()) return nullptr;
    auto result = results.front();
    results.pop();
    return env->NewStringUTF(result.c_str());
}
