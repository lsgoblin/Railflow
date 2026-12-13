package com.railflow.ai;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.rail.CityPlanner.Plan;
import com.railflow.common.Params;
import com.railflow.rail.AiRailTools.Receipt;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("web")
public class AiIntentService {
    private static final String PROMPT = """
            你是 RailFlow 的铁路行程意图解析器。只输出一个 JSON 对象，使用下面的字段，未知或本轮未改字段填 null。
            {"origin":null,"destination":null,"region":null,"suggestedCity":null,"departureDate":null,
             "departureOffsetDays":null,"referenceDate":null,"minimumTransferMinutes":null,"preference":null,"stops":[],
             "operation":null,"boundary":null,"continueWhen":null,"alternatives":null,"railPreferences":null}
            operation 必填：CREATE 新建行程、MODIFY 明确要求修改行程、QUERY 查询或仅预览、COMPARE 比较、
            EXPLAIN 解释已有方案、ATTRACTIONS 查询停留景点、GREETING 问候、OUT_OF_SCOPE 超出范围。
            纯问候和无关请求只填 operation。解释和景点也不提取铁路条件。包含实际铁路任务的消息按铁路任务分类。
            boundary 由 operation 决定：CREATE 和 MODIFY 必填 "ITINERARY_CHANGE"，
            QUERY 和 COMPARE 必填 "QUERY_ONLY"。“先推荐一个，我选了再改”也是 QUERY。
            解释、景点、问候及无关请求的 boundary 填 null。不能因为提到了地名、车站或日期就当作修改。
            补答、纠正、撤销单个条件时继承 context.operation 和 context.boundary（特别是 QUERY_ONLY），
            只有用户明确改变任务目标或要求应用修改时才改类型或边界。没有可靠上下文时不推定修改。
            QUERY_ONLY 后只说“采用这个”等指向已有候选的请求仍保留查询边界，不能用重新规划来代替应用候选。
            条件式任务把首查条件放在通常的铁路字段里。仅在用户明确说无匹配后再查时填 continueWhen 为 NO_MATCH，
            不把超时、失败、部分结果或日期越界当作无匹配。
            alternatives 为 null 表示沿用，[] 表示撤销全部授权，非空数组为用户明确授权的完整备选列表。
            从一个已有任务转入新的铁路任务时，备选范围重新确认；没有新授权时填 []，不要沿用。
            每项用 departureDate 或 departureOffsetDays（仍相对于北京时间今天）、origin 或 destination 表示授权的替代日期或起终站。
            只填写用户允许替换的字段，同一候选的联合条件放在同一项。相对首查日期的“次日”按首查日期推算，
            首查日期不明确则不推断。纠正或撤销部分备选时输出剩余的完整列表。
            “查2026年11月16日的车，没车就查次日，只给候选”明确授权次日，例如：
            {"operation":"QUERY","boundary":"QUERY_ONLY","departureDate":"2026-11-16",
             "continueWhen":"NO_MATCH","alternatives":[{"departureDate":"2026-11-17"}],"stops":[]}
            用户没有明确授权或范围不清楚时不填备选，不能自行放宽日期或车站。“只给我候选”始终用 QUERY_ONLY。
            遇到当前不支持的继续条件，分类为 QUERY 并使用 QUERY_ONLY，不得简化成直接创建或修改。
            只提取 message 本轮提出的新条件或明确补答。context 是当前有效行程、待补条件和本轮可用的上下文，
            用于判断补答含义。保留原条件的方法是输出 null，不要把旧条件重复输出，也不要默认出发地、日期或换乘间隔。
            origin/destination 是用户明确的城市、站名或站码。站名和站码一起出现时，只输出明确给出的站码，
            例如“北京南站VNP”填“VNP”，“南京南站（NKH）”填“NKH”。不要拼接站名和站码。
            目的地是区域时仅填 region 和可修改的具体 suggestedCity，
            例如“去新疆”给 region“新疆”、suggestedCity“乌鲁木齐”，不要填 destination。
            departureDate 和 referenceDate 用 yyyy-MM-dd。今天、明天、后天及几天后用整数 departureOffsetDays
            （包括 0），不同时输出两个出发日期字段。其他相对日期可按给定北京时间确定绝对日期。
            仅明确要求更换历史参考日时填写 referenceDate，单独提及出发日期不能填参考日。
            minimumTransferMinutes 是用户明确的最短换乘分钟数，偏好是短字符串，例如“慢节奏铁路出行”，
            不把“慢摇”转换成车型、席别或换乘约束。明确取消偏好用空字符串，无修改用 null。
            context.railPreferencesEnabled 为 true 时，可填 railPreferences 对象，字段为：
            targetTrip（会话中的正整数趟次；明确新开一趟用 0；目标指代不清用 -1；明确指向当前或待补这趟可为 null），
            earliest、latest（本轮明确的首班上车北京时间 HH:mm，未知用 null），clearWindow、clearTransfer（明确撤销条件用 true），
            sessionTransfer、sessionPreference（只有用户明确说该值适用于会话中各趟时才为 true），
            clarification（硬条件冲突、时段跨午夜或所指日期不清用 WINDOW；用户给出的换乘下限有冲突或不是有效正整数用 TRANSFER）。
            用户未指定换乘下限时无需补问。明确说某趟恢复默认或清空换乘下限时，使用 clearTransfer=true，分钟数用 null。
            不把当前时窗、已确认换乘或会话值复制到本轮输出。第二趟的条件不可指派给第一趟。
            撤销会话设置时同时标明会话范围。跨午夜先确认具体日期和该日时段，不猜测是哪一天。
            EXPLAIN 可只填目标趟次，其他普通对话将 railPreferences 留空。
            用户只说明软偏好或补充信息且尚未要求查车时，collectOnly 为 true。已进入查询、正在补答查询条件时为 false。
            中间停靠变更填 stops 数组，字段为 place、action、stayDays、position、relativeTo。
            动作为 STOP（加停或修改停留天数）、REMOVE（移除中间节点）、PASS（仅经过）、TRANSFER（指定换乘）、
            UNCLEAR（只说途经或经由，需问经过、换乘或停留）、CLEAR（撤销待补条件，保留已有行程节点）。
            stayDays 仅在 STOP 且用户说出天数时填正整数。
            STOP 或 UNCLEAR 若用户指定在另一个节点之前或之后，必须填写 position（BEFORE 或 AFTER）及 relativeTo（参照点名称或站码）。
            例如“在济南之前加停天津一天”输出 {"place":"天津","action":"STOP","stayDays":1,"position":"BEFORE","relativeTo":"济南"}。
            有前后要求但没说参照点时保留 position，relativeTo 填 null。没有位置要求时两字段均填 null。
            用户补答“下车停一天”等表达时，使用 context.pendingStops 中对应的地点，并输出新的 action。
            PASS、TRANSFER、REMOVE、CLEAR 的 stayDays、position、relativeTo 必须全为 null，即使待补条件有位置。
            已有修改草稿待澄清天津时，“只是经过”只更新动作：
            {"operation":"MODIFY","boundary":"ITINERARY_CHANGE","stops":[{"place":"天津","action":"PASS"}]}
            接着“那就下车停一天”只更新动作和天数，原位置由草稿保留：
            {"operation":"MODIFY","boundary":"ITINERARY_CHANGE","stops":[{"place":"天津","action":"STOP","stayDays":1}]}
            补答位置时使用 pendingStops 中尚待处理的停留地点及天数，只更新用户补充的参照点或前后方向。
            更正待补地点时先对原地点输出 CLEAR，再对新地点输出变更；明确跳过待补条件用 CLEAR。
            空行程中“想去南宁”是新建，尚缺出发地也必须填写 boundary：
            {"operation":"CREATE","boundary":"ITINERARY_CHANGE","destination":"南宁","stops":[]}
            已有行程时“把发车日期改到明天”是修改：
            {"operation":"MODIFY","boundary":"ITINERARY_CHANGE","departureOffsetDays":1,"stops":[]}
            不要输出路线、车次、票价、坐标、自由文本或其他字段。
            """;
    private static final Set<String> FIELDS = Set.of("origin", "destination", "region", "suggestedCity", "departureDate",
            "departureOffsetDays", "referenceDate", "minimumTransferMinutes", "preference", "stops",
            "operation", "boundary", "continueWhen", "alternatives", "railPreferences");
    private static final Set<String> RAIL_PREFERENCE_FIELDS = Set.of(
            "targetTrip", "earliest", "latest", "clearWindow", "clearTransfer", "sessionTransfer", "sessionPreference",
            "clarification", "collectOnly");
    private static final Set<String> STOP_FIELDS = Set.of("place", "action", "stayDays", "position", "relativeTo");
    private static final Set<String> ACTIONS = Set.of("STOP", "REMOVE", "PASS", "TRANSFER", "UNCLEAR", "CLEAR");
    private static final Set<String> ALTERNATIVE_FIELDS = Set.of("departureDate", "departureOffsetDays", "origin", "destination");

    private final String key;
    private final URI endpoint;
    private final String model;
    private final ObjectMapper mapper;
    private final ObjectReader json;
    private final Clock clock;
    private final Duration timeout;
    private final HttpClient client;
    private final Semaphore active = new Semaphore(1);

    @Autowired
    public AiIntentService(@Value("${DEEPSEEK_API_KEY:}") String key,
                           @Value("${DEEPSEEK_BASE_URL:https://api.deepseek.com}") String baseUrl,
                           @Value("${DEEPSEEK_MODEL:deepseek-flash}") String model, ObjectMapper mapper) {
        this(key, httpsEndpoint(baseUrl), model, mapper, Clock.system(ZoneOffset.ofHours(8)), Duration.ofSeconds(20));
    }

    AiIntentService(String key, URI endpoint, String model, ObjectMapper mapper, Clock clock, Duration timeout) {
        this.key = key.strip();
        this.endpoint = endpoint;
        this.model = model.strip();
        this.mapper = mapper;
        this.json = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
        this.clock = clock;
        this.timeout = timeout;
        this.client = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    private static URI httpsEndpoint(String baseUrl) {
        try {
            URI uri = URI.create(baseUrl.strip().replaceFirst("/+$", "") + "/chat/completions");
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null &&
                    uri.getQuery() == null && uri.getFragment() == null) return uri;
        } catch (IllegalArgumentException ignored) {
            // Invalid local configuration is reported through the API envelope.
        }
        return null;
    }

    Intent parse(String message, JsonNode context) {
        LocalDate today = LocalDate.now(clock);
        Intent intent = decode(requestModel(PROMPT + "当前北京时间日期：" + today, Map.of("message", message, "context", context),
                null, () -> {}, null), today);
        if (context.path("intentRouting").asBoolean(false) && intent.operation() == null) throw invalid();
        return intent;
    }

    String adviseRail(Receipt receipt, Instant deadline, Runnable beforeDispatch, Runnable checkActive) {
        var facts = new LinkedHashMap<String, Object>();
        facts.put("outcome", receipt.outcome());
        facts.put("departureDate", receipt.departureDate());
        facts.put("referenceDate", receipt.referenceDate());
        facts.put("datasetVersion", receipt.datasetVersion());
        facts.put("failedLeg", receipt.failedLeg());
        facts.put("matchedLegCount", receipt.plan() == null ? 0 : receipt.plan().legs().size());
        try {
            return AiRailAdvice.action(responseContent(requestModel(AiRailAdvice.PROMPT, facts, deadline,
                    beforeDispatch, checkActive)));
        } catch (IOException ex) {
            throw invalid();
        }
    }

    AiRailTurnService.Recommendation recommendRail(String preference,
            List<Plan> candidates, Instant deadline,
            Runnable beforeDispatch, Runnable checkActive) {
        var facts = candidates.stream().map(AiIntentService::recommendationFacts).toList();
        String prompt = """
                根据用户偏好，从已通过铁路规则校验的候选中选择一项。
                只输出 {"candidate":0,"fact":0}，索引均从 0 开始，fact 属于所选候选。
                候选的事实列表包含第一班车发车时间和实际换乘间隔。使用最能支持偏好的一项。
                对“换乘别太赶”比较可用换乘时间，结合接驳耗时，不能编造数据或放宽条件。
                """;
        try {
            JsonNode result = responseContent(requestModel(prompt, Map.of("preference", preference, "candidates", facts),
                    deadline, beforeDispatch, checkActive));
            if (!result.isObject() || result.size() != 2) throw invalid();
            Integer option = integer(result, "candidate", 0, facts.size() - 1);
            if (option == null) throw invalid();
            List<String> available = facts.get(option);
            Integer fact = integer(result, "fact", 0, available.size() - 1);
            if (fact == null) throw invalid();
            return new AiRailTurnService.Recommendation(option, "按你的偏好推荐：" + available.get(fact));
        } catch (IOException ex) {
            throw invalid();
        }
    }

    private static List<String> recommendationFacts(Plan plan) {
        var facts = new ArrayList<String>();
        var first = plan.legs().get(0).trains().get(0);
        facts.add(first.trip().trainName() + " 从" + first.trip().from().stopName()
                + " 于北京时间 " + first.departureDateTime().substring(11, 16) + " 出发。");
        for (var leg : plan.legs()) {
            for (int i = 0; i < leg.connections().size(); i++) {
                var connection = leg.connections().get(i);
                var arriving = leg.trains().get(i).trip();
                var leaving = leg.trains().get(i + 1).trip();
                facts.add(arriving.trainName() + " → " + leaving.trainName() + " 在" + arriving.to().stopName()
                        + "换乘，可用 " + duration(connection.availableSeconds())
                        + (connection.crossStation() ? "，接驳耗时 " + duration(connection.transferSeconds()) : "") + "。");
            }
        }
        return List.copyOf(facts);
    }

    private static String duration(long seconds) {
        return (seconds / 60) + " 分钟" + (seconds % 60 == 0 ? "" : " " + (seconds % 60) + " 秒");
    }

    private byte[] requestModel(String prompt, Object input, Instant deadline, Runnable beforeDispatch, Runnable checkActive) {
        if (key.isEmpty() || endpoint == null || model.isEmpty()) throw new ApiException(ErrorCode.AI_NOT_CONFIGURED);
        if (!active.tryAcquire()) throw new ApiException(ErrorCode.AI_BUSY);
        try {
            var payload = Map.of("model", model, "max_tokens", 1000, "thinking", Map.of("type", "disabled"),
                    "response_format", Map.of("type", "json_object"), "messages", List.of(
                            Map.of("role", "system", "content", prompt),
                            Map.of("role", "user", "content", mapper.writeValueAsString(input))));
            byte[] body = mapper.writeValueAsBytes(payload);
            Duration remaining = deadline == null ? timeout : Duration.between(clock.instant(), deadline);
            Duration requestTimeout = remaining.compareTo(timeout) < 0 ? remaining : timeout;
            if (requestTimeout.toMillis() <= 0) throw new AiRailTurnBudget.Stopped("time_budget");
            var request = HttpRequest.newBuilder(endpoint).timeout(requestTimeout)
                    .header("Authorization", "Bearer " + key).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            beforeDispatch.run();
            var pending = client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
            HttpResponse<byte[]> response;
            try {
                response = awaitResponse(pending, requestTimeout, checkActive);
            } catch (TimeoutException | InterruptedException | AiRailTurnBudget.Stopped | ApiException ex) {
                pending.cancel(true);
                throw ex;
            }
            return switch (response.statusCode()) {
                case 200 -> response.body();
                case 408, 504 -> throw new ApiException(ErrorCode.AI_TIMEOUT);
                case 429 -> throw new ApiException(ErrorCode.AI_BUSY);
                default -> throw new ApiException(ErrorCode.AI_UNAVAILABLE);
            };
        } catch (TimeoutException ex) {
            throw new ApiException(ErrorCode.AI_TIMEOUT);
        } catch (ExecutionException ex) {
            throw new ApiException(ex.getCause() instanceof java.net.http.HttpTimeoutException
                    ? ErrorCode.AI_TIMEOUT : ErrorCode.AI_UNAVAILABLE);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ApiException(ErrorCode.AI_UNAVAILABLE);
        } catch (IOException | IllegalArgumentException ex) {
            throw new ApiException(ErrorCode.AI_UNAVAILABLE);
        } finally {
            active.release();
        }
    }

    private static HttpResponse<byte[]> awaitResponse(CompletableFuture<HttpResponse<byte[]>> pending,
                                                      Duration timeout, Runnable checkActive)
            throws TimeoutException, ExecutionException, InterruptedException {
        if (checkActive == null) return pending.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        long deadline = System.nanoTime() + timeout.toNanos();
        long checkInterval = TimeUnit.MILLISECONDS.toNanos(100);
        while (true) {
            checkActive.run();
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) throw new TimeoutException();
            try {
                return pending.get(Math.min(remaining, checkInterval), TimeUnit.NANOSECONDS);
            } catch (TimeoutException ex) {
                if (remaining <= checkInterval) throw ex;
            }
        }
    }

    Intent decode(byte[] body, LocalDate today) {
        try {
            JsonNode data = responseContent(body);
            if (data == null || !data.isObject() || data.isEmpty()) throw invalid();
            checkFields(data, FIELDS);
            String origin = text(data, "origin", 64, false);
            String destination = text(data, "destination", 64, false);
            String region = text(data, "region", 64, false);
            String suggestion = text(data, "suggestedCity", 64, false);
            if ((suggestion != null && region == null) || (destination != null && region != null)) throw invalid();
            LocalDate departure = departureDate(data, today);
            var stops = new ArrayList<Stop>();
            JsonNode values = data.path("stops");
            if (!values.isMissingNode() && (!values.isArray() || values.size() > 12)) throw invalid();
            for (JsonNode stop : values) {
                if (!stop.isObject()) throw invalid();
                checkFields(stop, STOP_FIELDS);
                String place = text(stop, "place", 64, false);
                String action = text(stop, "action", 12, false);
                Integer stay = integer(stop, "stayDays", 1, Integer.MAX_VALUE);
                String position = text(stop, "position", 6, false);
                String relativeTo = text(stop, "relativeTo", 64, false);
                if (place == null || action == null || !ACTIONS.contains(action) || (stay != null && !"STOP".equals(action))) {
                    throw invalid();
                }
                if (position == null ? relativeTo != null
                        : (!"BEFORE".equals(position) && !"AFTER".equals(position))
                        || (!"STOP".equals(action) && !"UNCLEAR".equals(action))) throw invalid();
                stops.add(new Stop(place, action, stay, position, relativeTo));
            }
            LocalDate reference = date(data, "referenceDate");
            Integer transfer = integer(data, "minimumTransferMinutes", 1, Integer.MAX_VALUE);
            String preference = text(data, "preference", 120, true);
            Operation operation = enumValue(data, "operation", Operation.class);
            Boundary boundary = enumValue(data, "boundary", Boundary.class);
            ContinueWhen continueWhen = enumValue(data, "continueWhen", ContinueWhen.class);
            List<Alternative> alternatives = alternatives(data, today);
            RailPreferences railPreferences = railPreferences(data.path("railPreferences"));
            if (operation == null) {
                if (boundary != null || continueWhen != null || alternatives != null || railPreferences != null) throw invalid();
            } else {
                switch (operation) {
                    case CREATE, MODIFY -> {
                        if (boundary != Boundary.ITINERARY_CHANGE) throw invalid();
                    }
                    case QUERY, COMPARE -> {
                        if (boundary != Boundary.QUERY_ONLY) throw invalid();
                    }
                    case EXPLAIN, ATTRACTIONS, GREETING, OUT_OF_SCOPE -> {
                        if (boundary != null || continueWhen != null || alternatives != null || origin != null ||
                                destination != null || region != null || departure != null || reference != null ||
                                transfer != null || preference != null || !stops.isEmpty() ||
                                (railPreferences != null && (operation != Operation.EXPLAIN ||
                                        railPreferences.hasConditionChange()))) throw invalid();
                    }
                }
            }
            return new Intent(origin, destination, region, suggestion, departure, reference, transfer,
                    preference, List.copyOf(stops), operation, boundary, continueWhen, alternatives, railPreferences);
        } catch (IOException | DateTimeParseException | IllegalArgumentException ex) {
            throw invalid();
        }
    }

    private static RailPreferences railPreferences(JsonNode data) {
        if (data.isMissingNode() || data.isNull()) return null;
        if (!data.isObject()) throw invalid();
        checkFields(data, RAIL_PREFERENCE_FIELDS);
        String earliest = text(data, "earliest", 5, false);
        String latest = text(data, "latest", 5, false);
        if ((earliest != null && !earliest.matches("(?:[01][0-9]|2[0-3]):[0-5][0-9]")) ||
                (latest != null && !latest.matches("(?:[01][0-9]|2[0-3]):[0-5][0-9]"))) throw invalid();
        return new RailPreferences(integer(data, "targetTrip", -1, Integer.MAX_VALUE), earliest, latest,
                flag(data, "clearWindow"), flag(data, "clearTransfer"), flag(data, "sessionTransfer"),
                flag(data, "sessionPreference"), enumValue(data, "clarification", Clarification.class),
                flag(data, "collectOnly"));
    }

    private static boolean flag(JsonNode data, String field) {
        JsonNode value = data.path(field);
        if (value.isMissingNode() || value.isNull()) return false;
        if (!value.isBoolean()) throw invalid();
        return value.booleanValue();
    }

    private static List<Alternative> alternatives(JsonNode data, LocalDate today) {
        JsonNode values = data.get("alternatives");
        if (values == null || values.isNull()) return null;
        if (!values.isArray() || values.size() > 12) throw invalid();
        var alternatives = new ArrayList<Alternative>();
        for (JsonNode value : values) {
            if (!value.isObject()) throw invalid();
            checkFields(value, ALTERNATIVE_FIELDS);
            LocalDate departure = departureDate(value, today);
            String origin = text(value, "origin", 64, false);
            String destination = text(value, "destination", 64, false);
            if (departure == null && origin == null && destination == null) throw invalid();
            alternatives.add(new Alternative(departure, origin, destination));
        }
        return List.copyOf(alternatives);
    }

    private static <E extends Enum<E>> E enumValue(JsonNode data, String name, Class<E> type) {
        String value = text(data, name, 24, false);
        return value == null ? null : Enum.valueOf(type, value);
    }

    private static LocalDate departureDate(JsonNode data, LocalDate today) {
        LocalDate departure = date(data, "departureDate");
        Integer offset = integer(data, "departureOffsetDays", -3660, 3660);
        if (offset == null) return departure;
        if (departure != null) throw invalid();
        return today.plusDays(offset);
    }

    private JsonNode responseContent(byte[] body) throws IOException {
        JsonNode root = json.readTree(body);
        if (root == null) throw invalid();
        JsonNode choice = root.path("choices").path(0);
        JsonNode content = choice.path("message").path("content");
        if (!"stop".equals(choice.path("finish_reason").textValue()) || !content.isTextual() ||
                content.textValue().isBlank() || content.textValue().length() > 6000) throw invalid();
        return json.readTree(content.textValue());
    }

    private static void checkFields(JsonNode node, Set<String> known) {
        var names = node.fieldNames();
        while (names.hasNext()) if (!known.contains(names.next())) throw invalid();
    }

    private static String text(JsonNode data, String name, int max, boolean allowEmpty) {
        JsonNode field = data.get(name);
        if (field == null || field.isNull()) return null;
        if (!field.isTextual()) throw invalid();
        String value = Params.trimUnicodeWhitespace(field.textValue());
        if ((!allowEmpty && value.isEmpty()) || value.length() > max || value.chars().anyMatch(Character::isISOControl)) {
            throw invalid();
        }
        return value;
    }

    private static LocalDate date(JsonNode data, String name) {
        String value = text(data, name, 10, false);
        if (value == null) return null;
        LocalDate date = LocalDate.parse(value);
        if (value.length() != 10 || date.getYear() < 1) throw invalid();
        return date;
    }

    private static Integer integer(JsonNode data, String name, int min, int max) {
        JsonNode field = data.get(name);
        if (field == null || field.isNull()) return null;
        if (!field.isIntegralNumber() || !field.canConvertToInt() || field.intValue() < min || field.intValue() > max) {
            throw invalid();
        }
        return field.intValue();
    }

    private static ApiException invalid() {
        return new ApiException(ErrorCode.AI_INVALID_RESPONSE);
    }

    public record Intent(String origin, String destination, String region, String suggestedCity, LocalDate departureDate,
                         LocalDate referenceDate, Integer minimumTransferMinutes, String preference, List<Stop> stops,
                         Operation operation, Boundary boundary, ContinueWhen continueWhen, List<Alternative> alternatives,
                         @JsonInclude(JsonInclude.Include.NON_NULL) RailPreferences railPreferences) {}

    public record RailPreferences(Integer targetTrip, String earliest, String latest, boolean clearWindow,
                                  boolean clearTransfer, boolean sessionTransfer, boolean sessionPreference,
                                  Clarification clarification, boolean collectOnly) {
        boolean hasConditionChange() {
            return earliest != null || latest != null || clearWindow || clearTransfer
                    || sessionTransfer || sessionPreference || clarification != null || collectOnly;
        }
    }

    public enum Clarification { WINDOW, TRANSFER }

    public record Stop(String place, String action, Integer stayDays, String position, String relativeTo) {}

    public enum Operation { CREATE, MODIFY, QUERY, COMPARE, EXPLAIN, ATTRACTIONS, GREETING, OUT_OF_SCOPE }

    public enum Boundary { QUERY_ONLY, ITINERARY_CHANGE }

    public enum ContinueWhen { NO_MATCH }

    public record Alternative(LocalDate departureDate, String origin, String destination) {}
}
