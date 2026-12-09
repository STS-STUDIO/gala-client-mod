package org.polyfrost.polyplus.client.utils;

public final class SessionTokens {
    private SessionTokens() {}

    /**
     * Returns true only when the access token has the shape of a real 3-part JWT (header.payload.signature)
     * issued by Microsoft/Xbox/Mojang authentication rather than an offline/cracked placeholder.
     */
    public static boolean isLikelyMojangToken(String token) {
        if (token == null || token.length() < 20) return false;
        int firstDot = token.indexOf('.');
        if (firstDot <= 0) return false;
        int secondDot = token.indexOf('.', firstDot + 1);
        if (secondDot <= firstDot + 1 || secondDot >= token.length() - 1) return false;
        return token.indexOf('.', secondDot + 1) == -1;
    }
}
