package io.github.malfallah.oneremote.relay;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;
import android.util.Base64;
import android.util.Log;
import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import io.github.muntashirakon.adb.AdbPairingRequiredException;
import io.github.muntashirakon.adb.AdbStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Date;
import java.util.concurrent.TimeUnit;
import org.bouncycastle.asn1.ASN1EncodableVector;
import org.bouncycastle.asn1.ASN1Integer;
import org.bouncycastle.asn1.DERBitString;
import org.bouncycastle.asn1.DERSequence;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.AlgorithmIdentifier;
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo;
import org.bouncycastle.asn1.x509.TBSCertificate;
import org.bouncycastle.asn1.x509.Time;
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator;

/**
 * Puts the Chromecast's ADB port 5555 back after a restart, which closes it (and switches Wireless debugging off).
 * With WRITE_SECURE_SETTINGS (granted once over ADB, kept across restarts) this app switches Wireless debugging on
 * again, connects to it with the same key the Chromecast already approved, and asks adbd for port 5555, as
 * {@code adb tcpip 5555} does from a PC.
 */
final class WirelessAdb {

    private static final String TAG = "KeyRelay";

    enum Result { OPENED, NOT_APPROVED, FAILED }

    private WirelessAdb() {
    }

    /** Blocks for up to half a minute: not on the main thread. OPENED once adbd has been asked to listen on 5555. */
    static Result reopenPort(Context context) {
        if (context.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "port 5555 closed, and no WRITE_SECURE_SETTINGS to reopen it");
            return Result.NOT_APPROVED;
        }
        try {
            Settings.Global.putInt(context.getContentResolver(), "adb_wifi_enabled", 1);
        } catch (SecurityException e) {
            Log.w(TAG, "Wireless debugging: " + e);
            return Result.FAILED;
        }
        try (Manager m = new Manager(context)) {
            m.setApi(Build.VERSION.SDK_INT);
            m.setTimeout(10, TimeUnit.SECONDS);
            if (!m.connectTls(context, 20000)) return Result.FAILED;
            try (AdbStream s = m.openStream("tcpip:5555")) {
                byte[] reply = new byte[256];
                int n = s.openInputStream().read(reply);
                Log.i(TAG, "Wireless debugging: " + (n > 0 ? new String(reply, 0, n, StandardCharsets.UTF_8).trim() : "asked for 5555"));
            }
            return Result.OPENED;
        } catch (AdbPairingRequiredException e) {
            Log.w(TAG, "Wireless debugging: this app's approval was dropped; approve it again (see work/README.md)");
            return Result.NOT_APPROVED;
        } catch (Exception e) {
            Log.w(TAG, "Wireless debugging: " + e);
            return Result.FAILED;
        }
    }

    /** libadb with TvLink's key pair (the "adbkey" file), wrapped in the self-signed certificate TLS needs. */
    private static final class Manager extends AbsAdbConnectionManager {
        private final PrivateKey key;
        private final Certificate certificate;

        Manager(Context context) throws Exception {
            TvLink.keyPair(context);  // makes the key on first use
            key = readKey(new File(context.getFilesDir(), "adbkey"));
            certificate = selfSigned(key);
        }

        @Override
        protected PrivateKey getPrivateKey() {
            return key;
        }

        @Override
        protected Certificate getCertificate() {
            return certificate;
        }

        @Override
        protected String getDeviceName() {
            return "keyrelay";
        }
    }

    private static PrivateKey readKey(File file) throws Exception {
        String pem = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
                .replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.decode(pem, Base64.DEFAULT)));
    }

    private static Certificate selfSigned(PrivateKey key) throws Exception {
        RSAPrivateCrtKey rsa = (RSAPrivateCrtKey) key;
        byte[] publicKey = KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(rsa.getModulus(), rsa.getPublicExponent())).getEncoded();
        AlgorithmIdentifier sha256Rsa = new AlgorithmIdentifier(PKCSObjectIdentifiers.sha256WithRSAEncryption);
        X500Name name = new X500Name("CN=keyrelay");
        V3TBSCertificateGenerator tbs = new V3TBSCertificateGenerator();
        tbs.setSerialNumber(new ASN1Integer(BigInteger.ONE));
        tbs.setIssuer(name);
        tbs.setSubject(name);
        tbs.setStartDate(new Time(new Date(0)));
        tbs.setEndDate(new Time(new Date(4102444800000L)));  // 2100
        tbs.setSignature(sha256Rsa);
        tbs.setSubjectPublicKeyInfo(SubjectPublicKeyInfo.getInstance(publicKey));
        TBSCertificate body = tbs.generateTBSCertificate();
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(key);
        signer.update(body.getEncoded());
        ASN1EncodableVector cert = new ASN1EncodableVector();
        cert.add(body);
        cert.add(sha256Rsa);
        cert.add(new DERBitString(signer.sign()));
        return CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(new DERSequence(cert).getEncoded()));
    }
}
