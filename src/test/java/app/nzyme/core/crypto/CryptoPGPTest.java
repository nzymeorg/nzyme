package app.nzyme.core.crypto;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.crypto.tls.TLSKeyAndCertificate;
import com.google.common.base.Strings;
import app.nzyme.core.MockNzyme;
import app.nzyme.core.util.FilePermissions;
import org.joda.time.DateTime;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

import static org.testng.Assert.*;

public class CryptoPGPTest {

    @SuppressWarnings({"resource", "ResultOfMethodCallIgnored"})
    @BeforeMethod
    public void clean() throws IOException, InterruptedException {
        CryptoTestUtils.cleanFiles(CryptoTestUtils.CRYPTO_TEST_FOLDER);
        CryptoTestUtils.cleanDB();
    }

    private String readKeyIdFromDB(NzymeNode nzyme) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT key_signature FROM crypto_keys " +
                        "WHERE node_id = :node_id AND key_type = 'PGP'")
                        .bind("node_id", nzyme.getNodeInformation().id())
                        .mapTo(String.class)
                        .one()
        );
    }

    @Test
    public void testInitialize() throws Crypto.CryptoInitializationException, IOException {
        NzymeNode mockNzyme = new MockNzyme();

        File privateFile = Paths.get(CryptoTestUtils.CRYPTO_TEST_FOLDER.toString(), Crypto.PGP_PRIVATE_KEY_FILE_NAME).toFile();
        File publicFile = Paths.get(CryptoTestUtils.CRYPTO_TEST_FOLDER.toString(), Crypto.PGP_PUBLIC_KEY_FILE_NAME).toFile();

        new Crypto(mockNzyme).initialize();

        assertTrue(privateFile.exists());
        assertTrue(publicFile.exists());

        assertTrue(Files.readAllBytes(privateFile.toPath()).length > 0);
        assertTrue(Files.readAllBytes(publicFile.toPath()).length > 0);
        assertFalse(Strings.isNullOrEmpty(readKeyIdFromDB(mockNzyme)));
    }

    @Test
    public void testInitializeDoesNotRegenerateKeysOnEachInit() throws Crypto.CryptoInitializationException, IOException {
        NzymeNode mockNzyme = new MockNzyme();

        Path privatePath = Paths.get(CryptoTestUtils.CRYPTO_TEST_FOLDER.toString(), Crypto.PGP_PRIVATE_KEY_FILE_NAME);
        Path publicPath = Paths.get(CryptoTestUtils.CRYPTO_TEST_FOLDER.toString(), Crypto.PGP_PUBLIC_KEY_FILE_NAME);

        new Crypto(mockNzyme).initialize(false);
        byte[] secret1 = Files.readAllBytes(privatePath);
        byte[] public1 = Files.readAllBytes(publicPath);
        String sig1 = readKeyIdFromDB(mockNzyme);

        new Crypto(mockNzyme).initialize(false);
        byte[] secret2 = Files.readAllBytes(privatePath);
        byte[] public2 = Files.readAllBytes(publicPath);
        String sig2 = readKeyIdFromDB(mockNzyme);

        assertEquals(secret1, secret2);
        assertEquals(public1, public2);
        assertNotNull(sig1);
        assertNotNull(sig2);
        assertEquals(sig1, sig2);
    }

    @Test
    public void testInitializeRegeneratesKeysIfSecretMissing() throws Crypto.CryptoInitializationException, IOException {
        NzymeNode mockNzyme = new MockNzyme();

        Path privatePath = Paths.get(CryptoTestUtils.CRYPTO_TEST_FOLDER.toString(), Crypto.PGP_PRIVATE_KEY_FILE_NAME);
        Path publicPath = Paths.get(CryptoTestUtils.CRYPTO_TEST_FOLDER.toString(), Crypto.PGP_PUBLIC_KEY_FILE_NAME);

        new Crypto(mockNzyme).initialize();
        byte[] secret1 = Files.readAllBytes(privatePath);
        byte[] public1 = Files.readAllBytes(publicPath);
        String sig1 = readKeyIdFromDB(mockNzyme);

        CryptoTestUtils.cleanDB();
        privatePath.toFile().delete();

        new Crypto(mockNzyme).initialize();
        byte[] secret2 = Files.readAllBytes(privatePath);
        byte[] public2 = Files.readAllBytes(publicPath);
        String sig2 = readKeyIdFromDB(mockNzyme);

        assertNotEquals(secret1, secret2);
        assertNotEquals(public1, public2);
        assertNotNull(sig1);
        assertNotNull(sig2);
        assertNotEquals(sig1, sig2);
    }

    @Test
    public void testInitializeRegeneratesKeysIfPublicMissing() throws Crypto.CryptoInitializationException, IOException {
        NzymeNode mockNzyme = new MockNzyme();

        Path privatePath = Paths.get(CryptoTestUtils.CRYPTO_TEST_FOLDER.toString(), Crypto.PGP_PRIVATE_KEY_FILE_NAME);
        Path publicPath = Paths.get(CryptoTestUtils.CRYPTO_TEST_FOLDER.toString(), Crypto.PGP_PUBLIC_KEY_FILE_NAME);

        new Crypto(mockNzyme).initialize();
        byte[] secret1 = Files.readAllBytes(privatePath);
        byte[] public1 = Files.readAllBytes(publicPath);
        String sig1 = readKeyIdFromDB(mockNzyme);

        CryptoTestUtils.cleanDB();
        publicPath.toFile().delete();

        new Crypto(mockNzyme).initialize();
        byte[] secret2 = Files.readAllBytes(privatePath);
        byte[] public2 = Files.readAllBytes(publicPath);
        String sig2 = readKeyIdFromDB(mockNzyme);

        assertNotEquals(secret1, secret2);
        assertNotEquals(public1, public2);
        assertNotNull(sig1);
        assertNotNull(sig2);
        assertNotEquals(sig1, sig2);
    }

    @Test
    public void testInitializeRegeneratesKeysIfPublicAndSecretMissing() throws Crypto.CryptoInitializationException, IOException {
        NzymeNode mockNzyme = new MockNzyme();

        Path privatePath = Paths.get(CryptoTestUtils.CRYPTO_TEST_FOLDER.toString(), Crypto.PGP_PRIVATE_KEY_FILE_NAME);
        Path publicPath = Paths.get(CryptoTestUtils.CRYPTO_TEST_FOLDER.toString(), Crypto.PGP_PUBLIC_KEY_FILE_NAME);

        new Crypto(mockNzyme).initialize();
        byte[] secret1 = Files.readAllBytes(privatePath);
        byte[] public1 = Files.readAllBytes(publicPath);
        String sig1 = readKeyIdFromDB(mockNzyme);

        CryptoTestUtils.cleanDB();
        privatePath.toFile().delete();
        publicPath.toFile().delete();

        new Crypto(mockNzyme).initialize();
        byte[] secret2 = Files.readAllBytes(privatePath);
        byte[] public2 = Files.readAllBytes(publicPath);
        String sig2 = readKeyIdFromDB(mockNzyme);

        assertNotEquals(secret1, secret2);
        assertNotEquals(public1, public2);
        assertNotNull(sig1);
        assertNotNull(sig2);
        assertNotEquals(sig1, sig2);
    }

    private NzymeNode nodeOfExistingCluster() {
        NzymeNode mockNzyme = new MockNzyme();

        // The first call creates the cluster if this database has none. The second one joins it.
        mockNzyme.getClusterManager().initialize();
        mockNzyme.getClusterManager().initialize();
        assertTrue(mockNzyme.getClusterManager().joinedExistingCluster());

        return mockNzyme;
    }

    private UUID registerOtherNodeWithKeys(NzymeNode nzyme) {
        UUID otherNode = UUID.randomUUID();
        nzyme.getNodeManager().registerSelf(otherNode);
        nzyme.getDatabase().useHandle(handle -> {
            handle.createUpdate("UPDATE nodes SET name = 'another-node' WHERE uuid = :uuid")
                    .bind("uuid", otherNode)
                    .execute();
            handle.createUpdate("INSERT INTO crypto_keys(node_id, node_name, key_type, key_signature, created_at) " +
                            "VALUES(:node_id, 'another-node', 'PGP', 'ABCDEF0123456789', NOW())")
                    .bind("node_id", otherNode)
                    .execute();
        });

        return otherNode;
    }

    private void assertFailsWithoutKeys(NzymeNode nzyme) {
        File privateFile = Paths.get(CryptoTestUtils.CRYPTO_TEST_FOLDER.toString(), Crypto.PGP_PRIVATE_KEY_FILE_NAME).toFile();
        File publicFile = Paths.get(CryptoTestUtils.CRYPTO_TEST_FOLDER.toString(), Crypto.PGP_PUBLIC_KEY_FILE_NAME).toFile();

        try {
            new Crypto(nzyme).initialize(false);
            fail("Initialized without the PGP keys of an existing cluster.");
        } catch (Crypto.CryptoInitializationException e) {
            assertTrue(e.getMessage().startsWith("PGP keys of this cluster not found"), e.getMessage());
        }

        assertFalse(privateFile.exists());
        assertFalse(publicFile.exists());
    }

    @Test
    public void testInitializeFailsIfKeysMissingInExistingClusterWithoutOtherNode() {
        assertFailsWithoutKeys(nodeOfExistingCluster());
    }

    @Test
    public void testInitializeFailsIfKeysMissingAndOtherNodeHasNoKeys() {
        NzymeNode mockNzyme = nodeOfExistingCluster();
        registerOtherNodeWithKeys(mockNzyme);
        mockNzyme.getDatabase().useHandle(handle -> handle.execute("DELETE FROM crypto_keys"));

        assertFailsWithoutKeys(mockNzyme);
    }

    @Test
    public void testInitializeFailsIfKeysMissingAndOtherNodeIsNotRunning() {
        NzymeNode mockNzyme = nodeOfExistingCluster();
        UUID otherNode = registerOtherNodeWithKeys(mockNzyme);
        mockNzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE nodes SET last_seen = :last_seen WHERE uuid = :uuid")
                        .bind("last_seen", DateTime.now().minusMinutes(10))
                        .bind("uuid", otherNode)
                        .execute()
        );

        assertFailsWithoutKeys(mockNzyme);
    }

    @Test
    public void testInitializeFailsIfKeysMissingAndOtherNodeIsDeleted() {
        NzymeNode mockNzyme = nodeOfExistingCluster();
        UUID otherNode = registerOtherNodeWithKeys(mockNzyme);
        mockNzyme.getNodeManager().deleteNode(otherNode);

        assertFailsWithoutKeys(mockNzyme);
    }

    @Test
    public void testInitializeWaitsForKeysOfRunningNode() throws Exception, Crypto.CryptoInitializationException {
        Path privatePath = Paths.get(CryptoTestUtils.CRYPTO_TEST_FOLDER.toString(), Crypto.PGP_PRIVATE_KEY_FILE_NAME);
        Path publicPath = Paths.get(CryptoTestUtils.CRYPTO_TEST_FOLDER.toString(), Crypto.PGP_PUBLIC_KEY_FILE_NAME);

        // Keys of the cluster, as the other node would send them.
        new Crypto(new MockNzyme()).initialize(false);
        byte[] privateKey = Files.readAllBytes(privatePath);
        byte[] publicKey = Files.readAllBytes(publicPath);
        CryptoTestUtils.cleanFiles(CryptoTestUtils.CRYPTO_TEST_FOLDER);
        CryptoTestUtils.cleanDB();

        NzymeNode mockNzyme = nodeOfExistingCluster();
        registerOtherNodeWithKeys(mockNzyme);

        Thread provider = new Thread(() -> {
            try {
                Thread.sleep(1000);
                FilePermissions.writeOwnerOnly(privatePath, privateKey);
                Files.write(publicPath, publicKey);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        provider.start();

        new Crypto(mockNzyme).initialize(false);
        provider.join();

        assertEquals(Files.readAllBytes(privatePath), privateKey);
        assertEquals(Files.readAllBytes(publicPath), publicKey);
    }

    @Test
    public void testEncryptionDecryption() throws Crypto.CryptoInitializationException, Crypto.CryptoOperationException {
        NzymeNode mockNzyme = new MockNzyme();
        Crypto crypto = new Crypto(mockNzyme);
        crypto.initialize();

        byte[] value = "IT IS A SECRET.".getBytes();

        byte[] encrypted = crypto.encryptWithClusterKey(value);
        byte[] decrypted = crypto.decryptWithClusterKey(encrypted);

        assertEquals(decrypted, value);
    }

    @Test(expectedExceptions = { Crypto.CryptoOperationException.class }, expectedExceptionsMessageRegExp = "Cannot decrypt value.")
    public void testEncryptionDecryptionFailsWithWrongKey() throws Crypto.CryptoInitializationException, Crypto.CryptoOperationException {
        Path privatePath = Paths.get(CryptoTestUtils.CRYPTO_TEST_FOLDER.toString(), Crypto.PGP_PRIVATE_KEY_FILE_NAME);

        NzymeNode mockNzyme = new MockNzyme();
        Crypto crypto = new Crypto(mockNzyme);
        crypto.initialize();

        byte[] value = "IT IS A SECRET.".getBytes();
        byte[] encrypted = crypto.encryptWithClusterKey(value);

        crypto.initialize();
        privatePath.toFile().delete();

        crypto.decryptWithClusterKey(encrypted);
    }

    @Test
    public void testGenerateSelfSignedTLSCertificate() throws Crypto.CryptoOperationException, IOException, InterruptedException {
        Crypto crypto = new Crypto(new MockNzyme());
        TLSKeyAndCertificate tlsData = crypto.generateTLSCertificate("CN=localhost.localdomain", 12);
    }



}