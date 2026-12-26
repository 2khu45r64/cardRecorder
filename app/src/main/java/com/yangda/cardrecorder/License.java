package com.yangda.cardrecorder;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

final class License {
    static final String KEY = "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA3c8FbHQmJ4OY8xbiHDBQ4JiIdrAVPikvgruT8zRSv07cNdnwAMNFbuA+PUbXzE7amuECa6ywZyXOBRIEiAjByUBdkkzhNr7z6908VkDH7viZYLg2ebrCR2CFKyLQ+AL+cZlOGkJEVZrhltLCV4Eca8eR6t3Af/vAM/EMCfIeXqxOiAI3GLO7O6SKCqLmsmhsyTw89mxuv56ZDyN6W8YfNsfAGBclgJsBBgqpC7RPmHN+Uzuj41ZJ9QxM9e4Awi/vf22MXvltTscVclGVw6BHwG9pf2iIBUlbWIy3ReS/A8RnPQ3Di2CrqXzj9+AsJIclDoeURPrOAl9cu1LU3cbOzQIDAQAB";
    final String plan;
    final long expires;

    private License(String plan, long expires) {
        this.plan = plan;
        this.expires = expires;
    }

    static PublicKey publicKey() throws GeneralSecurityException {
        return KeyFactory.getInstance("RSA").generatePublic(
                new X509EncodedKeySpec(Base64.getDecoder().decode(KEY)));
    }

    static License check(String token, String device, long now, PublicKey key)
            throws GeneralSecurityException {
        String[] parts = token.split("\\.", -1);
        if (parts.length != 5 || !parts[0].equals("CR1")
                || !parts[1].matches("[0-9A-F]{20}") || !parts[3].matches("[0-9]{10}"))
            throw new IllegalArgumentException("卡密格式错误，请完整粘贴");
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(key);
        verifier.update(token.substring(0,token.lastIndexOf('.')).getBytes(StandardCharsets.US_ASCII));
        byte[] signature;
        try {
            signature = Base64.getUrlDecoder().decode(parts[4]);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("卡密格式错误");
        }
        if (!verifier.verify(signature)) throw new IllegalArgumentException("卡密无效");
        if (!parts[1].equals(device)) throw new IllegalArgumentException("卡密与本机设备码不符");
        long issued = Long.parseLong(parts[3])*1000L;
        if (now < issued-300000L) throw new IllegalArgumentException("请检查手机和发卡电脑的时间");
        String plan;
        int days;
        switch (parts[2]) {
            case "D": plan="天卡"; days=1; break;
            case "W": plan="周卡"; days=7; break;
            case "M": plan="月卡"; days=30; break;
            case "P": return new License("永久卡",Long.MAX_VALUE);
            default: throw new IllegalArgumentException("卡种无效");
        }
        long end = issued + days*86400000L;
        if (now >= end) throw new IllegalArgumentException("卡密已到期，请重新激活");
        return new License(plan,end);
    }
}
