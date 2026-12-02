import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import java.io.File;
import java.io.FileInputStream;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Signs an APK with a local keystore and verifies the v2/v3 signature. */
public final class SignApk {
    public static void main(String[] a) throws Exception {
        if (a.length != 5) throw new IllegalArgumentException("usage: SignApk <keystore> <alias> <password> <input.apk> <output.apk>");
        char[] pass = a[2].toCharArray();
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        try (FileInputStream in = new FileInputStream(a[0])) { ks.load(in, pass); }
        PrivateKey key = (PrivateKey) ks.getKey(a[1], pass);
        if (key == null) throw new IllegalArgumentException("alias not found: " + a[1]);
        List<X509Certificate> chain = new ArrayList<>();
        for (java.security.cert.Certificate c : ks.getCertificateChain(a[1])) chain.add((X509Certificate) c);
        ApkSigner.SignerConfig signer = new ApkSigner.SignerConfig.Builder(a[1], key, chain).build();
        new ApkSigner.Builder(Collections.singletonList(signer))
                .setInputApk(new File(a[3])).setOutputApk(new File(a[4]))
                .setMinSdkVersion(28).setV1SigningEnabled(true).setV2SigningEnabled(true)
                .setV3SigningEnabled(true).setV4SigningEnabled(false).setAlignmentPreserved(true)
                .build().sign();
        ApkVerifier.Result r = new ApkVerifier.Builder(new File(a[4]))
                .setMinCheckedPlatformVersion(28).setMaxCheckedPlatformVersion(37).build().verify();
        System.out.println("verified=" + r.isVerified() + " v1=" + r.isVerifiedUsingV1Scheme()
                + " v2=" + r.isVerifiedUsingV2Scheme() + " v3=" + r.isVerifiedUsingV3Scheme()
                + " errors=" + r.getErrors());
        if (!r.isVerified() || !r.isVerifiedUsingV3Scheme())
            throw new IllegalStateException("signature verification failed");
    }
}
