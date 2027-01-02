package com.jachwisunbae.admin.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jachwisunbae.admin.web.AdminAuthenticationFilter;
import jakarta.servlet.http.Cookie;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

public final class AdminTestSession {

    public static final String ORIGIN = "http://localhost:3000";
    public static final String CODE = "test-only-admin-code";
    private static final String HASH = new BCryptPasswordEncoder(12).encode(CODE);

    private AdminTestSession() {
    }

    public static Cookie login(MockMvc mvc, JdbcTemplate jdbc, String id) throws Exception {
        jdbc.update("INSERT INTO admin_accounts (admin_id, code_hash) VALUES (?, ?)", id, HASH);
        String header = mvc.perform(post(AdminAuthenticationFilter.SESSIONS)
                        .header(HttpHeaders.ORIGIN, ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"adminId\":\"" + id + "\",\"code\":\"" + CODE + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader(HttpHeaders.SET_COOKIE);
        return new Cookie(AdminAuthenticationFilter.COOKIE, header.split("[=;]", 3)[1]);
    }
}
