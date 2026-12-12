package com.thanh.cinetogether.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;

import com.thanh.cinetogether.TestcontainersConfiguration;

/**
 * The hosting platform (Render) is behind Cloudflare: the connection comes from a Cloudflare address, and X-Forwarded-For names the real
 * client. The web server believes that header only when the connection comes from a proxy it trusts, so the addresses of Cloudflare must be
 * trusted (seen on the deployed service: without this every request looked like a client of its own, and the limit of the public rooms
 * never applied). An address that is not a proxy must never be trusted, or anybody could name any client.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ProxyTrustSettingsTests {

    @Autowired
    private Environment environment;

    private boolean trusted(String address) {
        String regex = environment.getRequiredProperty("server.tomcat.remoteip.internal-proxies");
        return Pattern.compile(regex).matcher(address).matches();
    }

    // Addresses the deployed service really saw as the connection, and the edges of some of Cloudflare's ranges.
    @Test
    void theAddressesOfCloudflareAreTrusted() {
        for (String address : new String[] { "104.22.66.245", "104.22.224.40", "162.159.98.220", "162.158.179.165", "172.68.225.11",
                "173.245.48.0", "173.245.63.255", "198.41.128.0", "198.41.255.255", "131.0.72.1", "2606:4700:0:0:0:0:0:1" }) {
            assertThat(trusted(address)).as(address).isTrue();
        }
    }

    @Test
    void addressesThatAreNotProxiesAreNotTrusted() {
        for (String address : new String[] { "8.8.8.8", "171.250.163.154", "203.0.113.5", "173.245.64.0", "198.41.127.255", "172.63.255.255",
                "172.72.0.0", "104.15.255.255", "104.28.0.0", "2606:4701:0:0:0:0:0:1" }) {
            assertThat(trusted(address)).as(address).isFalse();
        }
    }

    // The private network of the platform and the machine itself stay trusted, as before.
    @Test
    void thePrivateNetworkAndTheLoopbackAreStillTrusted() {
        for (String address : new String[] { "10.1.2.3", "192.168.0.5", "127.0.0.1", "172.16.0.1", "172.31.255.255", "0:0:0:0:0:0:0:1" }) {
            assertThat(trusted(address)).as(address).isTrue();
        }
        assertThat(trusted("172.15.0.1")).isFalse();
        assertThat(trusted("172.32.0.1")).isFalse();
    }

}
