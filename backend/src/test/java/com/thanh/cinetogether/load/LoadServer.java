package com.thanh.cinetogether.load;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;

import com.thanh.cinetogether.CinetogetherApplication;

/**
 * The application as it runs in production, started as its own process by the load tests, with one change: tokens made by
 * {@link LoadServerConfig} are accepted, so thousands of users need no Supabase account. It lives in the test sources only and is
 * never part of the jar.
 */
public final class LoadServer {

    private LoadServer() {
    }

    public static void main(String[] args) {
        SpringApplication application = new SpringApplicationBuilder(CinetogetherApplication.class, LoadServerConfig.class).build();
        application.run(args);
    }

}
