package com.cloudy.ai;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import fi.iki.elonen.NanoHTTPD;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

@CapacitorPlugin(name = "CloudyServer")
public class CloudyServerPlugin extends Plugin {
    private Srv server;
    private volatile Set<String> keys = new HashSet<>();
    private final Map<String, CompletableFuture<String>> pending = new ConcurrentHashMap<>();

    private Set<String> parse(String csv) {
        Set<String> s = new HashSet<>();
        if (csv != null) for (String k : csv.split(",")) if (!k.trim().isEmpty()) s.add(k.trim());
        return s;
    }

    @PluginMethod
    public void start(PluginCall call) {
        try {
            if (server != null) server.stop();
            keys = parse(call.getString("keys", ""));
            server = new Srv(call.getInt("port", 8080), call.getString("html", ""));
            server.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false);
            JSObject r = new JSObject();
            r.put("ip", ip());
            call.resolve(r);
        } catch (Exception e) {
            call.reject(String.valueOf(e.getMessage()));
        }
    }

    @PluginMethod
    public void setKeys(PluginCall call) {
        keys = parse(call.getString("keys", ""));
        call.resolve();
    }

    @PluginMethod
    public void stop(PluginCall call) {
        if (server != null) { server.stop(); server = null; }
        call.resolve();
    }

    @PluginMethod
    public void respond(PluginCall call) {
        CompletableFuture<String> f = pending.remove(call.getString("id"));
        if (f != null) f.complete(call.getString("text", ""));
        call.resolve();
    }

    private String ip() {
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (!a.isLoopbackAddress() && a instanceof Inet4Address && a.isSiteLocalAddress())
                        return a.getHostAddress();
        } catch (Exception ignored) {}
        return "unknown";
    }

    private class Srv extends NanoHTTPD {
        private final String html;

        Srv(int port, String html) { super(port); this.html = html; }

        private Response cors(Response r) {
            r.addHeader("Access-Control-Allow-Origin", "*");
            r.addHeader("Access-Control-Allow-Headers", "authorization,content-type,x-api-key");
            r.addHeader("Access-Control-Allow-Methods", "POST,GET,OPTIONS");
            return r;
        }

        private Response err(Response.IStatus st, String msg) {
            try {
                JSONObject e = new JSONObject().put("message", msg).put("type", "invalid_request_error");
                return cors(newFixedLengthResponse(st, "application/json", new JSONObject().put("error", e).toString()));
            } catch (Exception x) {
                return cors(newFixedLengthResponse(st, "text/plain", msg));
            }
        }

        private String token(IHTTPSession s) {
            String a = s.getHeaders().get("authorization");
            String k = (a != null && a.startsWith("Bearer ")) ? a.substring(7).trim() : s.getHeaders().get("x-api-key");
            return (k != null && keys.contains(k.trim())) ? k.trim() : null;
        }

        @Override
        public Response serve(IHTTPSession s) {
            Method m = s.getMethod();
            String u = s.getUri();
            if (Method.OPTIONS.equals(m)) return cors(newFixedLengthResponse(Response.Status.OK, "text/plain", ""));
            if (Method.GET.equals(m) && "/".equals(u)) return newFixedLengthResponse(Response.Status.OK, "text/html", html);
            final String tok = token(s);
            if (tok == null) return err(Response.Status.UNAUTHORIZED, "Wrong, missing or deleted API key");
            try {
                if (Method.GET.equals(m) && "/v1/models".equals(u)) {
                    JSONObject mod = new JSONObject().put("id", "cloudy-local").put("object", "model");
                    JSONObject out = new JSONObject().put("object", "list").put("data", new JSONArray().put(mod));
                    return cors(newFixedLengthResponse(Response.Status.OK, "application/json", out.toString()));
                }
                if (!Method.POST.equals(m) || !"/v1/chat/completions".equals(u))
                    return err(Response.Status.NOT_FOUND, "Use POST /v1/chat/completions or GET /v1/models");
                Map<String, String> files = new HashMap<>();
                s.parseBody(files);
                JSONObject body = new JSONObject(files.get("postData"));
                String id = UUID.randomUUID().toString();
                CompletableFuture<String> f = new CompletableFuture<>();
                pending.put(id, f);
                JSObject ev = new JSObject();
                ev.put("id", id);
                ev.put("key", tok);
                ev.put("messages", body.getJSONArray("messages").toString());
                notifyListeners("request", ev);
                String text;
                try {
                    text = f.get(300, TimeUnit.SECONDS);
                } catch (Exception t) {
                    pending.remove(id);
                    return err(Response.Status.INTERNAL_ERROR, "The model took too long to answer");
                }
                if (body.optBoolean("stream", false)) {
                    JSONObject delta = new JSONObject().put("role", "assistant").put("content", text);
                    JSONObject ch = new JSONObject().put("index", 0).put("delta", delta).put("finish_reason", "stop");
                    JSONObject chunk = new JSONObject().put("object", "chat.completion.chunk").put("choices", new JSONArray().put(ch));
                    return cors(newFixedLengthResponse(Response.Status.OK, "text/event-stream", "data: " + chunk + "\n\ndata: [DONE]\n\n"));
                }
                JSONObject msg = new JSONObject().put("role", "assistant").put("content", text);
                JSONObject choice = new JSONObject().put("index", 0).put("message", msg).put("finish_reason", "stop");
                JSONObject out = new JSONObject().put("object", "chat.completion").put("choices", new JSONArray().put(choice));
                return cors(newFixedLengthResponse(Response.Status.OK, "application/json", out.toString()));
            } catch (Exception e) {
                return err(Response.Status.BAD_REQUEST, "Bad request: send JSON with a messages list");
            }
        }
    }
}
