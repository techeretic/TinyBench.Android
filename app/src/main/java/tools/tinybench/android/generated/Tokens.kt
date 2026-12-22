// Made by scripts/sync-from-ios.ps1. Do not edit.
package tools.tinybench.android.generated

data class TokenPair(val light: Long, val dark: Long)

data class CategoryTokens(val fill: TokenPair, val ink: TokenPair)

object Tokens {
    val background = TokenPair(0xFFFAFAF7, 0xFF0F0F0D)
    val surface = TokenPair(0xFFFFFFFF, 0xFF181816)
    val sunken = TokenPair(0xFFF1F1EC, 0xFF22221F)
    val ink = TokenPair(0xFF111111, 0xFFF2F2EC)
    val muted = TokenPair(0xFF5C5C55, 0xFFA5A59C)
    val row = TokenPair(0xFFD9D9D1, 0xFF34342F)
    val brand = TokenPair(0xFFFF4D2E, 0xFFFF4D2E)
    val success = TokenPair(0xFF08784A, 0xFF3DDC8F)
    val danger = TokenPair(0xFFC4321A, 0xFFFF7A5C)

    val categories = mapOf(
        "pdf" to CategoryTokens(TokenPair(0xFFFF4D2E, 0xFFFF4D2E), TokenPair(0xFF111111, 0xFF111111)),
        "developer" to CategoryTokens(TokenPair(0xFF2F5BFF, 0xFF2F5BFF), TokenPair(0xFFFFFFFF, 0xFFFFFFFF)),
        "text" to CategoryTokens(TokenPair(0xFFFFD23F, 0xFFFFD23F), TokenPair(0xFF111111, 0xFF111111)),
        "design" to CategoryTokens(TokenPair(0xFFFF9AD5, 0xFFFF9AD5), TokenPair(0xFF111111, 0xFF111111)),
        "images" to CategoryTokens(TokenPair(0xFF14B86E, 0xFF14B86E), TokenPair(0xFF111111, 0xFF111111)),
        "utilities" to CategoryTokens(TokenPair(0xFF111111, 0xFFF2F2EC), TokenPair(0xFFFAFAF7, 0xFF111111)),
        "security" to CategoryTokens(TokenPair(0xFF7055FF, 0xFF7055FF), TokenPair(0xFFFFFFFF, 0xFFFFFFFF)),
        "media" to CategoryTokens(TokenPair(0xFFC6F432, 0xFFC6F432), TokenPair(0xFF111111, 0xFF111111)),
        "ai" to CategoryTokens(TokenPair(0xFFE7E7E0, 0xFF3A3A35), TokenPair(0xFF111111, 0xFFF2F2EC)),
    )
}
