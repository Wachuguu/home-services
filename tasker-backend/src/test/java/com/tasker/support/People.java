package com.tasker.support;

import com.jayway.jsonpath.JsonPath;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** Uses the server the way the app does. */
public class People {

    public static final String PASSWORD = "purple kettle on the roof";

    private final MockMvc mvc;
    private final FakeSmsSender sms;

    public People(MockMvc mvc, FakeSmsSender sms) {
        this.mvc = mvc;
        this.sms = sms;
    }

    public MockHttpServletResponse call(HttpMethod method, String path, String token, String body) throws Exception {
        MockHttpServletRequestBuilder call = request(method, "/api/v1/" + path);
        if (token != null) call.header("Authorization", "Bearer " + token);
        if (body != null) call.contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(call).andReturn().getResponse();
    }

    public MockHttpServletResponse post(String path, String token, String body) throws Exception {
        return call(HttpMethod.POST, path, token, body);
    }

    /** With an Idempotency-Key, as the app sends when it creates something. */
    public MockHttpServletResponse post(String path, String token, String body, String key) throws Exception {
        return mvc.perform(request(HttpMethod.POST, "/api/v1/" + path).header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
    }

    /** A good request for cleaning a one-bedroom home in Rongai. */
    public static String cleaningRequest(int service, int size) {
        return """
                {"serviceId":%d,"sizeId":%d,"latitude":-1.3958,"longitude":36.762,"estate":"Olekasasi",\
                "landmark":"Blue gate near the Total station","description":"Two windows are high","startsAt":"2027-01-06T07:00:00Z"}"""
                .formatted(service, size);
    }

    public MockHttpServletResponse get(String path, String token) throws Exception {
        return call(HttpMethod.GET, path, token, null);
    }

    public MockHttpServletResponse register(String name, String phone, String role) throws Exception {
        return register(name, phone, role, PASSWORD);
    }

    public MockHttpServletResponse register(String name, String phone, String role, String password) throws Exception {
        return post("auth/register", null, """
                {"fullName":"%s","phoneNumber":"%s","password":"%s","role":"%s","deviceId":"%s phone"}"""
                .formatted(name, phone, password, role, name));
    }

    public MockHttpServletResponse login(String phone, String password, String device) throws Exception {
        return post("auth/login", null, """
                {"phoneNumber":"%s","password":"%s","deviceId":"%s"}""".formatted(phone, password, device));
    }

    /** A new person with a verified phone. Returns the access token. */
    public String verified(String name, String phone, String role) throws Exception {
        String token = read(register(name, phone, role), "$.accessToken");
        post("me/phone/code", token, null);
        post("me/phone/verify", token, "{\"code\":\"" + lastCode() + "\"}");
        return token;
    }

    public String lastCode() {
        Matcher code = Pattern.compile("\\b\\d{6}\\b").matcher(sms.messages().getLast().text());
        if (!code.find()) throw new AssertionError("No code in the last SMS");
        return code.group();
    }

    public static String read(MockHttpServletResponse response, String path) throws Exception {
        Object value = JsonPath.read(response.getContentAsString(), path);
        return value == null ? null : value.toString();
    }
}
