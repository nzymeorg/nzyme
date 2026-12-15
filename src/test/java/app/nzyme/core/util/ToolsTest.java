package app.nzyme.core.util;

import org.testng.annotations.Test;

import static org.testng.Assert.*;

public class ToolsTest {

    @Test
    public void testIsValidMacAddress() {
        assertTrue(Tools.isValidMacAddress("18:7C:0B:D7:14:38"));
        assertTrue(Tools.isValidMacAddress("18:7c:0B:D7:14:38"));
        assertTrue(Tools.isValidMacAddress("18:7c:0b:d7:14:38"));
        assertFalse(Tools.isValidMacAddress("1x:7c:0b:d7:14:38"));
        assertFalse(Tools.isValidMacAddress("18:7c:0b:d7:14:38:14"));
        assertFalse(Tools.isValidMacAddress("18-7C-0B-D7-14-38"));
        assertFalse(Tools.isValidMacAddress(""));
        assertFalse(Tools.isValidMacAddress(" "));
        assertFalse(Tools.isValidMacAddress("abc"));
        assertFalse(Tools.isValidMacAddress("187C0BD71438"));
    }

    @Test
    public void testIsSafeID() {
        assertTrue(Tools.isSafeNodeName("abc"));
        assertTrue(Tools.isSafeNodeName("abc123"));
        assertTrue(Tools.isSafeNodeName("123abc"));
        assertTrue(Tools.isSafeNodeName("ab123c"));
        assertTrue(Tools.isSafeNodeName("abC"));
        assertTrue(Tools.isSafeNodeName("ABC"));
        assertTrue(Tools.isSafeNodeName("ABC123"));
        assertTrue(Tools.isSafeNodeName("_abc"));
        assertTrue(Tools.isSafeNodeName("-abc"));
        assertTrue(Tools.isSafeNodeName("a-bc"));
        assertTrue(Tools.isSafeNodeName("a_bc"));
        assertTrue(Tools.isSafeNodeName("a-123bc"));
        assertTrue(Tools.isSafeNodeName("abc_"));
        assertTrue(Tools.isSafeNodeName("abc-"));

        assertFalse(Tools.isSafeNodeName("a$bc"));
        assertFalse(Tools.isSafeNodeName("a$ bc"));
        assertFalse(Tools.isSafeNodeName("a$bc"));
        assertFalse(Tools.isSafeNodeName("abc "));
        assertFalse(Tools.isSafeNodeName(" abc"));
        assertFalse(Tools.isSafeNodeName("&abc"));
        assertFalse(Tools.isSafeNodeName("a&bc"));
        assertFalse(Tools.isSafeNodeName("1a$bc"));
        assertFalse(Tools.isSafeNodeName("1$abc"));
    }

    @Test
    public void testIsValidEmailAddress() {
        assertTrue(Tools.isValidEmailAddress("admin@example.org"));
        assertTrue(Tools.isValidEmailAddress("First.Last+tag@Sub.Example.org"));
        assertFalse(Tools.isValidEmailAddress(null));
        assertFalse(Tools.isValidEmailAddress(""));
        assertFalse(Tools.isValidEmailAddress("admin"));
        assertFalse(Tools.isValidEmailAddress("admin@localhost"));
        assertFalse(Tools.isValidEmailAddress("Admin <admin@example.org>"));
        assertFalse(Tools.isValidEmailAddress("admin@example.org, other@example.org"));
        assertFalse(Tools.isValidEmailAddress("\"a b\"@example.org"));
        assertFalse(Tools.isValidEmailAddress("group:admin@example.org;"));
        assertFalse(Tools.isValidEmailAddress("admin@example.org\n"));
        assertFalse(Tools.isValidEmailAddress("admin@example.org\r\nBcc: other@example.org"));
        assertFalse(Tools.isValidEmailAddress("\u0430dmin@example.org"));
    }

    @Test
    public void testDefangLinks() {
        assertEquals(Tools.defangLinks("SSID [https://evil.com/login?a=b]"), "SSID [https[://]evil[.]com/login?a=b]");
        assertEquals(Tools.defangLinks("query for a1.b2.evil.zip."), "query for a1[.]b2[.]evil[.]zip.");
        assertEquals(Tools.defangLinks("www.evil.com"), "www[.]evil[.]com");
        assertEquals(Tools.defangLinks("user alice@example.org"), "user alice@example[.]org");
        assertEquals(Tools.defangLinks("b\u00fccher.example"), "b\u00fccher[.]example");
        assertEquals(Tools.defangLinks("evil.xn--p1ai"), "evil[.]xn--p1ai");
        assertEquals(Tools.defangLinks("evil\u3002com"), "evil[.]com");
        assertEquals(Tools.defangLinks("ftp://10.0.0.1/x"), "ftp[://]10.0.0.1/x");

        assertEquals(Tools.defangLinks("192.168.1.10 at -67.5 dBm on 2.4 GHz, v1.2.3"), "192.168.1.10 at -67.5 dBm on 2.4 GHz, v1.2.3");
        assertEquals(Tools.defangLinks("9C:05:D6:11:22:33 was seen. Again."), "9C:05:D6:11:22:33 was seen. Again.");
        assertEquals(Tools.defangLinks(".evil.com and evil.com.x1 and 10.0.0.1.evil.com"), "[.]evil[.]com and evil[.]com.x1 and 10[.]0[.]0[.]1[.]evil[.]com");
        assertEquals(Tools.defangLinks("a.b1 x..y a. .b"), "a.b1 x..y a. .b");
        assertEquals(Tools.defangLinks("a.".repeat(200000) + "1"), "a.".repeat(200000) + "1");
        assertEquals(Tools.defangLinks(""), "");
    }

}