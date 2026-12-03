package cc.huoyan.sample;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import cc.huoyan.sample.data.SampleFaceProofStore;
import cc.huoyan.sample.domain.SampleOperatorSession;

import static org.junit.Assert.*;

/**
 * 每项测试使用独立私有目录，只验证本次确认原图的身份绑定和一次登记归属。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleFaceProofStoreDeviceTest {
    @Test
    public void receiptBindsEveryIdentityFieldAndCannotBeReusedByAnotherRegistration() throws Exception {
        try (Fixture fixture = new Fixture()) {
            byte[] image = jpeg(0xff226688);
            SampleFaceProofStore.Proof proof = fixture.create(image);
            String owner = owner(), anotherOwner = owner();
            long verified = fixture.verified;
            expectIOException(() -> fixture.store.claim(proof.token, proof.sha256, 12, 731, "isolated-sdk", verified, owner));
            expectIOException(() -> fixture.store.claim(proof.token, proof.sha256, 11, 732, "isolated-sdk", verified, owner));
            expectIOException(() -> fixture.store.claim(proof.token, proof.sha256, 11, 731, "another-sdk", verified, owner));
            expectIOException(() -> fixture.store.claim(proof.token, proof.sha256, 11, 731, "isolated-sdk", verified + 1, owner));
            String otherHash = (proof.sha256.startsWith("0") ? "1" : "0") + proof.sha256.substring(1);
            expectIOException(() -> fixture.store.claim(proof.token, otherHash, 11, 731, "isolated-sdk", verified, owner));

            fixture.claim(proof, owner);
            fixture.claim(proof, owner);
            SampleOperatorSession session = fixture.session(proof, owner);
            assertArrayEquals("同页重建可以再次读取本人确认的原字节", image, fixture.store.read(session));
            expectIOException(() -> fixture.claim(proof, anotherOwner));
            expectIOException(() -> fixture.store.read(fixture.session(proof, anotherOwner)));
            expectIOException(() -> fixture.store.read(new SampleOperatorSession(12, 731, "隔离人员", verified,
                    "isolated-sdk", 0, proof.token, proof.sha256, owner)));
            expectIOException(() -> fixture.store.read(new SampleOperatorSession(11, 732, "隔离人员", verified,
                    "isolated-sdk", 0, proof.token, proof.sha256, owner)));
            expectIOException(() -> fixture.store.read(new SampleOperatorSession(11, 731, "隔离人员", verified,
                    "another-sdk", 0, proof.token, proof.sha256, owner)));
            expectIOException(() -> fixture.store.read(new SampleOperatorSession(11, 731, "隔离人员", verified + 1,
                    "isolated-sdk", 0, proof.token, proof.sha256, owner)));

            fixture.store.discard(proof.token, anotherOwner);
            fixture.store.discardUnclaimed(proof.token);
            assertArrayEquals("其他登记和无效回执都不能清理已归属原图", image, fixture.store.read(session));
            fixture.store.discard(session);
            assertFalse(fixture.photo(proof).exists());
            expectIOException(() -> fixture.store.read(session));

            SampleFaceProofStore.Proof unclaimed = fixture.create(image);
            fixture.store.discardUnclaimed(unclaimed.token);
            assertFalse("取消识别可清理未归属的本次照片", fixture.photo(unclaimed).exists());
        }
    }

    @Test
    public void missingOrChangedOriginalCannotBeClaimedOrSaved() throws Exception {
        try (Fixture fixture = new Fixture()) {
            byte[] image = jpeg(0xff228844);
            SampleFaceProofStore.Proof proof = fixture.create(image);
            String owner = owner();
            File photo = fixture.photo(proof);
            assertTrue(photo.delete());
            expectIOException(() -> fixture.claim(proof, owner));
            write(photo, image);
            fixture.claim(proof, owner);
            SampleOperatorSession session = fixture.session(proof, owner);
            assertTrue(photo.delete());
            expectIOException(() -> fixture.store.read(session));
            write(photo, jpeg(0xffdd8844));
            expectIOException(() -> fixture.claim(proof, owner));
            expectIOException(() -> fixture.store.read(session));
            write(photo, image);
            assertArrayEquals(image, fixture.store.read(session));
        }
    }

    private static String owner() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private static byte[] jpeg(int color) {
        Bitmap bitmap = Bitmap.createBitmap(48, 80, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, output));
        bitmap.recycle();
        return output.toByteArray();
    }

    private static void write(File file, byte[] bytes) throws IOException {
        try (FileOutputStream stream = new FileOutputStream(file)) {
            stream.write(bytes);
        }
    }

    private interface IoAction {
        void run() throws IOException;
    }

    private static void expectIOException(IoAction action) throws IOException {
        try {
            action.run();
            fail("身份不符、照片缺失或变更必须阻止凭证使用");
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    private static final class Fixture implements AutoCloseable {
        final File root;
        final SampleFaceProofStore store;
        final List<String> tokens = new ArrayList<>();
        final long verified = System.currentTimeMillis();

        Fixture() {
            Context app = InstrumentationRegistry.getInstrumentation().getTargetContext().getApplicationContext();
            root = new File(app.getCacheDir(), "sample-proof-test-" + UUID.randomUUID());
            Context isolated = new ContextWrapper(app) {
                @Override
                public Context getApplicationContext() {
                    return this;
                }

                @Override
                public File getFilesDir() {
                    return root;
                }
            };
            store = new SampleFaceProofStore(isolated);
        }

        SampleFaceProofStore.Proof create(byte[] bytes) throws IOException {
            SampleFaceProofStore.Proof proof = store.create(11, 731, "isolated-sdk", verified, bytes);
            tokens.add(proof.token);
            return proof;
        }

        void claim(SampleFaceProofStore.Proof proof, String owner) throws IOException {
            store.claim(proof.token, proof.sha256, 11, 731, "isolated-sdk", verified, owner);
        }

        SampleOperatorSession session(SampleFaceProofStore.Proof proof, String owner) {
            return new SampleOperatorSession(11, 731, "隔离人员", verified, "isolated-sdk", 0,
                    proof.token, proof.sha256, owner);
        }

        File photo(SampleFaceProofStore.Proof proof) {
            return new File(root, "pending-face-proofs/" + proof.token + ".jpg");
        }

        @Override
        public void close() {
            File directory = new File(root, "pending-face-proofs");
            for (String token : tokens)
                for (String suffix : new String[]{".jpg", ".json", ".json.bak", ".json.new"})
                    new File(directory, token + suffix).delete();
            directory.delete();
            root.delete();
        }
    }
}
