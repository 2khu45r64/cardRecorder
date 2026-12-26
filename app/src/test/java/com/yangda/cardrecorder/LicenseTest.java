package com.yangda.cardrecorder;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import org.junit.Test;
import static org.junit.Assert.*;

public class LicenseTest {
    private static final String DEVICE = "0123456789ABCDEF0123";
    private static final long START = 1800000000000L;

    private String issue(KeyPair pair, String type) throws Exception {
        String data = "CR1."+DEVICE+"."+type+"."+START/1000;
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(pair.getPrivate());
        signer.update(data.getBytes(StandardCharsets.US_ASCII));
        return data+"."+Base64.getUrlEncoder().withoutPadding().encodeToString(signer.sign());
    }

    @Test public void durationsAndBinding() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        int i = 0;
        for (int days : new int[]{1,7,30,0}) {
            String type = "DWMP".substring(i,i+1);
            i++;
            String token = issue(pair,type);
            long end = days==0 ? Long.MAX_VALUE : START+days*86400000L;
            assertEquals(end,License.check(token,DEVICE,START,pair.getPublic()).expires);
            assertEquals(end,License.check(token,DEVICE,end-1,pair.getPublic()).expires);
            if (days>0) assertThrows(IllegalArgumentException.class,
                    () -> License.check(token,DEVICE,end,pair.getPublic()));
            assertThrows(IllegalArgumentException.class,
                    () -> License.check(token,"OTHER",START,pair.getPublic()));
            assertThrows(IllegalArgumentException.class,
                    () -> License.check(token,DEVICE,START-300001L,pair.getPublic()));
            assertThrows(IllegalArgumentException.class,
                    () -> License.check(token,DEVICE,START,License.publicKey()));
        }
        String tampered = issue(pair,"D").replace(".D.",".P.");
        assertThrows(IllegalArgumentException.class,
                () -> License.check(tampered,DEVICE,START,pair.getPublic()));
        assertThrows(IllegalArgumentException.class,
                () -> License.check("invalid",DEVICE,START,pair.getPublic()));
    }
}
