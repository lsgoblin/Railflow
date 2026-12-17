package com.railflow.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.railflow.ai.AiIntentService.AttractionAction;
import com.railflow.ai.AiIntentService.AttractionCommand;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.places.AmapPlaceSearch;
import com.railflow.places.AmapPlaceSearch.Attraction;
import com.railflow.places.AmapPlaceSearch.Center;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("web")
final class AiAttractionTurnController {
    private final AmapPlaceSearch places;

    AiAttractionTurnController(AmapPlaceSearch places) {
        this.places = places;
    }

    record Candidates(int targetTrip, long itineraryVersion, Long nodeId, String city, Center center,
                      String keyword, List<String> exclude, int page, List<String> seen, List<Attraction> items,
                      String source, String coordinateSystem, String focusId) {}

    record Input(String requestId, Integer targetTrip, Long itineraryVersion, Long nodeId, String city,
                 String message, JsonNode attraction, Center station, Candidates current, List<Attraction> selected) {
        Result respond(String action, String reply, Candidates list, List<String> ids) {
            return new Result(requestId, targetTrip, itineraryVersion, nodeId, action, reply, list == null ? 0 : 1,
                    list, ids, list == null ? List.of() : list.items.stream().map(AiAttractionTurnController::tip).toList());
        }

        Result ask(String reply) {
            return respond("ASK", reply, null, List.of());
        }
    }

    record Result(String requestId, int targetTrip, long itineraryVersion, Long nodeId, String action,
                  String reply, int dispatchedCalls, Candidates list, List<String> poiIds, List<String> tips) {}

    @PostMapping("/api/ai/attraction-turn")
    ResponseEntity<Result> turn(@RequestBody Input input, HttpServletRequest request) {
        AiController.requireLocal(request);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(execute(input));
    }

    Result execute(Input in) {
        AttractionCommand cmd;
        try {
            cmd = AttractionCommand.decode(in.attraction);
        } catch (ApiException ex) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED);
        }
        if (!valid(in.requestId, 128) || !valid(in.message, 1000) || !valid(in.city, 64)
                || in.targetTrip == null || in.targetTrip < 1 || in.itineraryVersion == null || in.itineraryVersion < 0
                || in.nodeId != null && in.nodeId < 1 || in.station != null && !"STATION".equals(in.station.kind())
                || in.selected == null || !validItems(in.selected, in.city)) throw new ApiException(ErrorCode.VALIDATION_FAILED);
        if (cmd.city() != null && !sameCity(in.city, cmd.city())) return in.ask("请确认要探索哪一次停留。");
        Candidates c = in.current;
        if (c != null && (c.targetTrip != in.targetTrip || c.itineraryVersion != in.itineraryVersion
                || !Objects.equals(c.nodeId, in.nodeId) || !in.city.equals(c.city)
                || c.center != null && "STATION".equals(c.center.kind()) && !c.center.equals(in.station))) {
            return in.ask("行程或停留已变化，请重新查询景点。");
        }
        if (c != null && (!"AMAP".equals(c.source) || !"GCJ-02".equals(c.coordinateSystem)
                || c.page < 1 || c.page == Integer.MAX_VALUE || c.items == null || !validItems(c.items, in.city)
                || c.seen == null || c.seen.stream().anyMatch(id -> !valid(id, 64))
                || c.exclude == null || c.exclude.size() > 10 || c.exclude.stream().anyMatch(s -> !valid(s, 64)))) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED);
        }
        return switch (cmd.action()) {
            case ADD, REMOVE -> edit(in, cmd);
            case DETAIL, NEARBY -> describeOrSearch(in, cmd);
            case SEARCH -> search(in, cmd, in.station, false);
            case NEXT -> c == null ? in.ask("请先选定要换一批的景点列表。") : search(in, cmd, c.center, false);
            case SUMMARY -> in.respond("SUMMARY", "请查看按停留汇总的已选景点。", null, List.of());
        };
    }

    private static boolean valid(String value, int max) {
        return value != null && !value.isBlank() && value.length() <= max;
    }

    private static boolean sameCity(String city, String other) {
        return city.equals(other) || (city + "市").equals(other) || city.equals(other + "市");
    }

    private static boolean validItems(List<Attraction> items, String city) {
        return items.stream().allMatch(p -> p != null && valid(p.poiId(), 64) && valid(p.name(), 128)
                && (sameCity(city, p.city()) || sameCity(city, p.district()))
                && p.longitude() != null && p.latitude() != null);
    }

    private static Attraction unique(List<Attraction> items, String name) {
        var matches = items.stream().filter(p -> p.name().equals(name)).toList();
        return matches.size() == 1 ? matches.get(0) : null;
    }

    private static Attraction indexed(Candidates c, int n) {
        return c != null && n <= c.items.size() ? c.items.get(n - 1) : null;
    }

    private Result describeOrSearch(Input in, AttractionCommand cmd) {
        boolean nearby = cmd.action() == AttractionAction.NEARBY;
        int references = cmd.indices().size() + cmd.names().size() + (cmd.station() ? 1 : 0);
        if (references > 1) return in.ask("请指定一个地点。");
        if (nearby && cmd.station()) return search(in, cmd, in.station, false);
        Candidates c = in.current;
        Attraction point = null;
        if (!cmd.indices().isEmpty()) {
            point = indexed(c, cmd.indices().get(0));
        } else if (!cmd.names().isEmpty()) {
            String name = cmd.names().get(0);
            var matches = Stream.concat(c == null ? Stream.<Attraction>empty() : c.items.stream(), in.selected.stream())
                    .filter(p -> p.name().equals(name)).toList();
            if (matches.isEmpty()) return search(in, cmd, null, true);
            if (matches.stream().map(Attraction::poiId).distinct().count() == 1) point = matches.get(0);
        } else if (c != null) {
            if (c.focusId != null) point = Stream.concat(c.items.stream(), in.selected.stream())
                    .filter(p -> p.poiId().equals(c.focusId)).findFirst().orElse(null);
            else if (c.items.size() == 1) point = c.items.get(0);
        }
        if (point == null) return in.ask("请按当前列表序号或地图预览确认一个地点。");
        if (!nearby) return in.respond("DETAIL", point.name() + "。" + tip(point), null, List.of(point.poiId()));
        return search(in, cmd, new Center("POI", point.name(), point.longitude(), point.latitude(), point.poiId()), false);
    }

    private Result search(Input in, AttractionCommand cmd, Center center, boolean locating) {
        Candidates c = in.current;
        boolean next = cmd.action() == AttractionAction.NEXT;
        int page = next ? c.page + 1 : 1;
        String keyword = locating ? cmd.names().get(0) : next ? c.keyword : cmd.keyword();
        var exclude = locating ? List.<String>of() : next ? c.exclude : cmd.exclude();
        var seen = new LinkedHashSet<String>();
        if (next) {
            seen.addAll(c.seen);
            c.items.forEach(p -> seen.add(p.poiId()));
        }
        var result = places.attractions(in.city, keyword, null, page, center);
        var items = result.items().stream().filter(p -> !seen.contains(p.poiId()))
                .filter(p -> exclude.stream().noneMatch(term -> p.name().contains(term)
                        || p.category() != null && p.category().contains(term))).toList();
        items.forEach(p -> seen.add(p.poiId()));
        var list = new Candidates(in.targetTrip, in.itineraryVersion, in.nodeId, in.city, center, keyword,
                exclude, page, List.copyOf(seen), items, result.source(), result.coordinateSystem(), null);
        String scope = center != null ? "以" + center.name() + "为中心，距离为直线距离。"
                : (cmd.station() ? "尚未匹配到达站，" : "") + "按" + in.city + "全城查询。";
        String reply = items.isEmpty() ? (next ? "本批没有更多匹配，请调整条件。" : "没有匹配地点，请调整条件。")
                : locating ? "请核对地址，按序号确认地点后继续。" : "以下是高德返回的候选。";
        return in.respond(cmd.action().name(), scope + reply, list, List.of());
    }

    private static String tip(Attraction p) {
        String category = p.category();
        if (category == null || category.isBlank()) return "缺少类别资料，暂无法判断适合的玩法。";
        String suggestion = category.contains("博物馆") || category.contains("展览") ? "可先了解展览主题。"
                : category.contains("公园") || category.contains("风景") ? "可考虑散步、拍摄风景。"
                : category.contains("古迹") || category.contains("古建筑") ? "可留意建筑细节，拍摄前确认现场规定。"
                : "可先查看地点和周边环境，再决定是否前往。";
        return "高德类别为“" + category + "”。玩法建议：" + suggestion;
    }

    private static final Pattern ADD = Pattern.compile("加入|添加|加上|放进|加到|选中|收进");
    private static final Pattern REMOVE = Pattern.compile("移除|删除|删掉|去掉|移出|取消选择");
    private static final Pattern UNCERTAIN = Pattern.compile("不|别|勿|没|是否|能否|如果|假如|吗|[?？]");

    private static Result edit(Input in, AttractionCommand cmd) {
        boolean add = cmd.action() == AttractionAction.ADD;
        if (in.nodeId == null || !(add ? ADD : REMOVE).matcher(in.message).find()
                || UNCERTAIN.matcher(in.message).find() || (add ? REMOVE : ADD).matcher(in.message).find())
            return in.ask("请明确要加入或移除的停留、景点名称或序号。");
        var ids = new LinkedHashSet<String>();
        var unresolved = new ArrayList<String>();
        var choices = add ? (in.current == null ? List.<Attraction>of() : in.current.items) : in.selected;
        for (int index : cmd.indices()) {
            Attraction point = indexed(in.current, index);
            if (point != null && mentionsIndex(in.message, index)
                    && choices.stream().anyMatch(p -> p.poiId().equals(point.poiId()))) ids.add(point.poiId());
            else unresolved.add("第" + index + "项");
        }
        for (String name : cmd.names()) {
            Attraction point = unique(choices, name);
            if (point != null && in.message.contains(name)) ids.add(point.poiId());
            else unresolved.add(name);
        }
        String reply = unresolved.isEmpty() ? "" : "请确认" + String.join("、", unresolved) + "对应的地点。";
        if (ids.isEmpty()) return in.ask(reply.isEmpty() ? "请指出景点名称或序号。" : reply);
        return in.respond(cmd.action().name(), reply, null, List.copyOf(ids));
    }

    private static boolean mentionsIndex(String message, int n) {
        String numeral = n <= 10 ? "|" + "一二三四五六七八九十".charAt(n - 1) : "";
        return Pattern.compile("(?:第|、|和|及|[,，]|加入|移除|删除) *(" + n + numeral + ")(?![0-9一二三四五六七八九十])")
                .matcher(message).find();
    }
}
