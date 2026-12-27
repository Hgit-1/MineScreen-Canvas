package dev.minescreen.network;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class WebAccessPolicyTest {
    private final WebAccessPolicy defaults = new WebAccessPolicy(List.of(), false, false, false, false);

    @Test
    void emptyListAllowsPublicWebButOnlyWeb() {
        for (String url : List.of("http://example.org:8080/page", "https://cdn.example.org/",
                "http://8.8.8.8/", "https://[2606:4700:4700::1111]/")) {
            assertTrue(defaults.allowsReference(URI.create(url)), url);
        }
        for (String url : List.of("file:///tmp/test", "vnc://example.org", "javascript:alert(1)",
                "https://user@example.org/", "http://example.org:65536", "//example.org")) {
            assertFalse(defaults.allowsReference(URI.create(url)), url);
        }
    }

    @Test
    void listedHostsMatchAtDomainBoundariesAndRetainHttpSwitch() {
        var domains = List.of(" Example.ORG ");
        var strict = new WebAccessPolicy(domains, false, false, false, false);
        var http = new WebAccessPolicy(domains, true, false, false, false);
        assertTrue(strict.allowsReference(URI.create("https://example.org/")));
        assertTrue(strict.allowsReference(URI.create("https://cdn.example.org./")));
        assertFalse(strict.allowsReference(URI.create("http://example.org/")));
        assertTrue(http.allowsReference(URI.create("http://cdn.example.org/")));
        assertFalse(http.allowsReference(URI.create("https://notexample.org/")));
        assertFalse(http.allowsReference(URI.create("https://example.org.invalid/")));
        assertFalse(http.allowsReference(URI.create("http://8.8.8.8/")));
    }

    @Test
    void privateLiteralsAndNoncanonicalAddressesAreNotPublicWeb() {
        for (String host : List.of("localhost", "test.localhost.", "0.0.0.0", "127.0.0.1", "127.1",
                "0177.0.0.1", "2130706433", "0x7f000001", "10.1.2.3", "192.168.0.1", "172.16.0.1",
                "169.254.169.254", "100.64.0.1", "224.0.0.1", "[::]", "[::1]", "[::ffff:127.0.0.1]",
                "[fe80::1]", "[fd00::1]", "[ff02::1]")) {
            for (String scheme : List.of("https", "http")) {
                assertFalse(defaults.allowsReference(URI.create(scheme + "://" + host + "/")), host);
            }
        }
    }

    @Test
    void everyResolvedAddressNeedsItsOwnPermission() throws UnknownHostException {
        URI page = URI.create("http://example.org/");
        assertTrue(defaults.allowsAddress(page, InetAddress.getByName("8.8.8.8")));
        var privateOnly = new WebAccessPolicy(List.of(), true, false, true, false);
        InetAddress lan = InetAddress.getByName("192.168.1.5");
        assertFalse(defaults.allowsAddress(page, lan));
        assertTrue(privateOnly.allowsAddress(page, lan));
        assertFalse(privateOnly.allowsAddress(page, InetAddress.getLoopbackAddress()));
        assertFalse(privateOnly.allowsAddress(page, InetAddress.getByName("169.254.169.254")));
        assertFalse(new WebAccessPolicy(List.of(), false, false, true, false).allowsAddress(page, lan));
    }
}
