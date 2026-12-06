package edu.course.market;

import com.google.gson.*;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import static edu.course.market.Market.*;

/** 唯一的联网出口。测试注入的是传输函数，生产地址不能通过配置更改。 */
final class DeepSeekClient {
    static final URI ENDPOINT=URI.create("https://api.deepseek.com/chat/completions");
    private static final Gson JSON=new GsonBuilder().setStrictness(Strictness.STRICT).create();
    interface Transport { CompletableFuture<String> post(String key,String body); }
    private final Transport transport;
    DeepSeekClient(Transport transport) { this.transport=transport; }
    DeepSeekClient() { this(httpTransport(ENDPOINT,Duration.ofSeconds(15))); }
    // 测试只允许环回地址；生产构造方法从不接受外部 URL。
    static DeepSeekClient loopback(int port,Duration timeout) {
        return new DeepSeekClient(httpTransport(URI.create("http://127.0.0.1:"+port+"/chat/completions"),timeout));
    }
    private static Transport httpTransport(URI endpoint,Duration timeout) {
        HttpClient http=HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5)).build();
        return (key,body)->{
            HttpRequest request=HttpRequest.newBuilder(endpoint).timeout(timeout)
                    .header("Authorization","Bearer "+key).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            return http.sendAsync(request,HttpResponse.BodyHandlers.ofString()).thenApply(response->{
                if(response.statusCode()!=200) throw new ApiFailure("接口返回 HTTP "+response.statusCode());
                return response.body();
            });
        };
    }
    static final class ApiFailure extends RuntimeException { ApiFailure(String message){ super(message); } }
    static String failure(Throwable error) {
        while(error instanceof CompletionException && error.getCause()!=null) error=error.getCause();
        if(error instanceof ApiFailure) return error.getMessage();
        if(error instanceof TimeoutException || error instanceof HttpTimeoutException) return "请求超时";
        return "网络或接口异常"; // 服务端正文、请求头和异常详情均不进入日志或界面。
    }
    CompletableFuture<String> request(String key,String model,Snapshot snapshot) {
        boolean probe=snapshot==null;
        String instruction=probe ? "Return the JSON object {\"ok\":true}." : DeepSeekStrategy.INSTRUCTION;
        String data=probe ? "ping" : JSON.toJson(DeepSeekStrategy.context(snapshot));
        String body=JSON.toJson(Map.of("model",model,"thinking",Map.of("type","disabled"),"stream",false,
                "max_tokens",probe?24:192,"response_format",Map.of("type","json_object"),"messages",List.of(
                Map.of("role","system","content",instruction), Map.of("role","user","content",data))));
        try {
            return transport.post(key,body).orTimeout(18,TimeUnit.SECONDS).thenApply(raw->{
                try {
                    if(raw.length()>32768) throw new JsonParseException("size");
                    var choice=object(raw).getAsJsonArray("choices").get(0).getAsJsonObject();
                    if(!"stop".equals(choice.get("finish_reason").getAsString())) throw new JsonParseException("unfinished");
                    return text(choice.getAsJsonObject("message"),"content");
                } catch(RuntimeException ex) { throw new ApiFailure("接口响应不完整"); }
            });
        } catch(RuntimeException ex) { return CompletableFuture.failedFuture(new ApiFailure("请求未能发送，请检查配置")); }
    }
    private static JsonObject object(String json) {
        return JSON.fromJson(json,JsonObject.class);
    }
    private static String text(JsonObject obj,String name) {
        JsonPrimitive field=obj.getAsJsonPrimitive(name);
        if(!field.isString()) throw new JsonParseException("string expected");
        return field.getAsString();
    }
    private static BigDecimal number(JsonObject obj,String name) {
        JsonPrimitive field=obj.getAsJsonPrimitive(name);
        if(!field.isNumber() || !field.getAsString().matches("[0-9]{1,13}(\\.[0-9]{1,2})?")) throw new JsonParseException("number expected");
        return field.getAsBigDecimal();
    }
    static boolean probeOk(String content) {
        try { var o=object(content); return o.size()==1 && o.getAsJsonPrimitive("ok").isBoolean() && o.get("ok").getAsBoolean(); }
        catch(RuntimeException ex) { return false; }
    }
    record Decision(Optional<Request> order,String reason) {}
    static Optional<Request> decision(String content,Set<String> symbols) { return parseDecision(content,symbols).order(); }
    static Decision parseDecision(String content,Set<String> symbols) {
        try {
            if(content.length()>2048) throw new JsonParseException("size");
            // 直接读字段保证重复键也会被拒绝，避免两个不同的 action 被静默覆盖。
            var reader=new com.google.gson.stream.JsonReader(new java.io.StringReader(content));
            reader.setStrictness(Strictness.STRICT); reader.beginObject(); JsonObject obj=new JsonObject();
            while(reader.hasNext()) {
                String name=reader.nextName();
                if(obj.has(name)) throw new JsonParseException("duplicate");
                obj.add(name,JSON.fromJson(reader,JsonElement.class));
            }
            reader.endObject();
            if(reader.peek()!=com.google.gson.stream.JsonToken.END_DOCUMENT) throw new JsonParseException("trailing");
            String action=text(obj,"action");
            String reason="模型未提供理由";
            if(obj.has("reason")) {
                reason=text(obj,"reason");
                if(reason.isBlank() || reason.length()>160) throw new JsonParseException("reason");
                reason=reason.replaceAll("[\\p{Cntrl}]"," ");obj.remove("reason");
            }
            if(action.equals("WAIT") && obj.size()==1) return new Decision(Optional.empty(),reason);
            Side side=Side.valueOf(action); String symbol=text(obj,"symbol");
            if(obj.size()!=4 || !symbols.contains(symbol)) throw new JsonParseException("fields");
            BigDecimal price=MatchingEngine.money(number(obj,"price")); int quantity=number(obj,"quantity").intValueExact();
            if(quantity<1 || quantity>1_000_000) throw new JsonParseException("quantity");
            return new Decision(Optional.of(new Request("D1",symbol,side,price,quantity)),reason);
        } catch(RuntimeException | java.io.IOException ex) { throw new ApiFailure("决策 JSON 或交易参数无效"); }
    }
}
