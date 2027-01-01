#include <jni.h>
#include <mbedtls/pkcs5.h>
#include <mbedtls/platform_util.h>

JNIEXPORT jbyteArray JNICALL
Java_info_plateaukao_einkbro_security_NativePin_derive(
        JNIEnv *env, jobject self, jbyteArray pin, jbyteArray salt, jint iterations) {
    unsigned char password[64], nonce[16], derived[32];
    jsize length = (*env)->GetArrayLength(env, pin);
    if (length < 1 || length > sizeof(password) ||
        (*env)->GetArrayLength(env, salt) != sizeof(nonce) || iterations <= 0) return NULL;

    (*env)->GetByteArrayRegion(env, salt, 0, sizeof(nonce), (jbyte *)nonce);
    (*env)->GetByteArrayRegion(env, pin, 0, length, (jbyte *)password);
    int status = mbedtls_pkcs5_pbkdf2_hmac_ext(MBEDTLS_MD_SHA256, password, length,
            nonce, sizeof(nonce), iterations, sizeof(derived), derived);
    mbedtls_platform_zeroize(password, sizeof(password));
    jbyteArray result = status == 0 ? (*env)->NewByteArray(env, sizeof(derived)) : NULL;
    if (result) (*env)->SetByteArrayRegion(env, result, 0, sizeof(derived), (jbyte *)derived);
    mbedtls_platform_zeroize(derived, sizeof(derived));
    return result;
}
