package com.secureflow.userservice;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class UserServiceApplicationTests {

    static {
        System.out.println(
                "TEST JVM TIMEZONE: " +
                        java.util.TimeZone.getDefault().getID()
        );
        System.out.println(
                "TEST JVM PROPERTY: " +
                        System.getProperty("user.timezone")
        );
    }

    @Test
    void contextLoads() {
        System.out.println("TEST JVM TIMEZONE: " +
                java.util.TimeZone.getDefault().getID());
    }

}
