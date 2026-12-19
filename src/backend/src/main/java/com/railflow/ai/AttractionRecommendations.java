package com.railflow.ai;

import com.railflow.ai.AiAttractionTurnController.Candidates;
import com.railflow.ai.AiAttractionTurnController.Input;
import com.railflow.ai.AiAttractionTurnController.Result;
import com.railflow.ai.AiIntentService.AttractionAction;
import com.railflow.ai.AiIntentService.AttractionCommand;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.places.AmapPlaceSearch;
import com.railflow.places.AmapPlaceSearch.Attraction;
import com.railflow.places.AmapPlaceSearch.Center;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("web")
final class AttractionRecommendations {
    private final AmapPlaceSearch places;
    private final AiIntentService model;

    AttractionRecommendations(AmapPlaceSearch places, AiIntentService model) {
        this.places = places;
        this.model = model;
    }

    record Preferences(List<String> interests, List<String> exclude, Integer timeLimitMinutes, String returnStation) {
        boolean valid() {
            return terms(interests) && terms(exclude) && (timeLimitMinutes == null || timeLimitMinutes > 0)
                    && (returnStation == null || validText(returnStation, 128));
        }

        private static boolean terms(List<String> terms) {
            return terms != null && terms.size() <= 10 && terms.stream().allMatch(t -> validText(t, 64));
        }

        private static boolean validText(String text, int max) {
            return text != null && !text.isBlank() && text.length() <= max
                    && text.chars().noneMatch(Character::isISOControl);
        }

        static Preferences previous(Candidates current) {
            if (current == null) return new Preferences(List.of(), List.of(), null, null);
            if (current.preferences() != null) return current.preferences();
            return new Preferences(current.keyword() == null ? List.of() : List.of(current.keyword()),
                    current.exclude(), null, null);
        }

        Preferences update(AttractionCommand cmd) {
            List<String> topics = cmd.interests();
            if (topics.isEmpty() && cmd.keyword() != null) topics = List.of(cmd.keyword());
            return new Preferences(merge(interests, topics, cmd.replace().contains("interests")),
                    merge(exclude, cmd.exclude(), cmd.replace().contains("exclude")),
                    cmd.timeLimitMinutes() != null || cmd.replace().contains("timeLimitMinutes")
                            ? cmd.timeLimitMinutes() : timeLimitMinutes,
                    cmd.returnStation() != null || cmd.replace().contains("returnStation")
                            ? cmd.returnStation() : returnStation);
        }

        private static List<String> merge(List<String> previous, List<String> additions, boolean replace) {
            var terms = new LinkedHashSet<String>();
            if (!replace) terms.addAll(previous);
            terms.addAll(additions);
            return List.copyOf(terms);
        }

        boolean active() {
            return !interests.isEmpty() || !exclude.isEmpty() || timeLimitMinutes != null || returnStation != null;
        }
    }

    private static final Pattern FACILITY = Pattern.compile("停车场|售票处|售票点|卫生间|公共厕所|游客服务中心|出入口|入口|出口|检票口");
    private static final Map<String, List<String>> TOPICS = Map.of(
            "历史文化", List.of("历史", "博物馆", "古迹", "遗址", "古建筑", "纪念馆", "文物"),
            "自然风光", List.of("自然", "山水", "公园", "风景", "森林", "湿地"),
            "美食", List.of("美食", "餐饮", "小吃", "餐厅"));

    private static boolean matches(Attraction item, String term) {
        return item.name().contains(term) || item.category() != null && item.category().contains(term);
    }

    private static boolean interested(Attraction item, Preferences prefs) {
        return prefs.interests().stream().anyMatch(term -> matches(item, term)
                || TOPICS.getOrDefault(term, List.of()).stream().anyMatch(word -> matches(item, word)));
    }

    private static String reason(Attraction item, Preferences prefs) {
        String where = (item.district() == null ? "" : item.district())
                + (item.address() == null ? "" : item.address());
        return (interested(item, prefs) ? "名称或类别与兴趣相符。" : "")
                + AiAttractionTurnController.tip(item) + (where.isBlank() ? "" : "位置：" + where + "。")
                + (item.distanceMeters() == null ? "" : "距中心直线约" + item.distanceMeters() + "米。");
    }

    private static final class Budget {
        final Instant deadline = Instant.now().plusSeconds(15);
        int modelCalls;
        int placeCalls;

        void dispatch() {
            if (placeCalls >= 3 || !Instant.now().isBefore(deadline))
                throw new ApiException(ErrorCode.PLACE_SEARCH_TIMEOUT);
            placeCalls++;
        }
    }

    Result search(Input in, AttractionCommand cmd, Center center, boolean locating) {
        var budget = new Budget();
        Candidates current = in.current();
        boolean next = cmd.action() == AttractionAction.NEXT;
        Preferences previous = Preferences.previous(current);
        Preferences prefs = next ? previous : previous.update(cmd);
        if (!prefs.valid()) return in.ask("筛选条件过多，请明确要保留哪些条件。");
        int page = next ? current.page() + 1 : 1;
        String named = locating || cmd.action() == AttractionAction.SEARCH && !cmd.names().isEmpty()
                ? cmd.names().get(0) : null;
        if (named != null && cmd.action() == AttractionAction.SEARCH) {
            for (String term : prefs.exclude()) {
                if (named.contains(term)) {
                    return in.ask("“" + named + "”与排除条件“" + term + "”冲突。是否取消该条件？"
                            + "如需查看，请说“取消排除" + term + "，查找" + named + "”。");
                }
            }
        }
        String keyword = next ? current.keyword() : named != null ? named : cmd.keyword();
        if (!next && keyword == null && !prefs.interests().isEmpty())
            keyword = prefs.interests().get(prefs.interests().size() - 1);
        boolean degraded = false;
        List<String> suggestions = List.of();
        if (!next && named == null && cmd.action() == AttractionAction.SEARCH) {
            try {
                // Leave at least one normal provider timeout for the city search.
                suggestions = model.attractionNames(in.city(), prefs, budget.deadline.minusSeconds(5),
                        () -> budget.modelCalls++);
            } catch (ApiException | AiRailTurnBudget.Stopped ex) {
                if (Thread.currentThread().isInterrupted()) throw ex;
                degraded = true;
                keyword = null;
            }
        }
        var seen = new LinkedHashSet<String>();
        if (next) {
            seen.addAll(current.seen());
            current.items().forEach(item -> seen.add(item.poiId()));
        }

        // Only the primary query owns the cursor. Named probes always start on page one.
        var verified = new LinkedHashMap<String, Attraction>();
        var parents = new LinkedHashMap<String, String>();
        boolean partial = false;
        boolean more = false;
        ApiException failure = null;
        if (!next || !Boolean.FALSE.equals(current.hasMore())) {
            try {
                var primary = places.page(in.city(), keyword, null, page, center, budget.deadline, budget::dispatch);
                more = primary.hasMore();
                partial = primary.incomplete();
                parents.putAll(primary.parents());
                for (var item : primary.result().items()) verified.putIfAbsent(item.poiId(), item);
            } catch (ApiException ex) {
                if (suggestions.isEmpty() || !recoverable(ex)) throw ex;
                page--; // Cursor counts successful primary pages only. NEXT retries this page.
                failure = ex;
                partial = true;
            }
        }
        for (String name : suggestions) {
            if (verified.values().stream().anyMatch(item -> item.name().equals(name))) continue;
            if (budget.placeCalls >= 3 || !Instant.now().isBefore(budget.deadline)) {
                partial = true;
                break;
            }
            try {
                var probe = places.page(in.city(), name, null, 1, null, budget.deadline, budget::dispatch);
                partial |= probe.incomplete();
                parents.putAll(probe.parents());
                for (var item : probe.result().items()) {
                    if (item.name().equals(name)) verified.putIfAbsent(item.poiId(), item);
                }
            } catch (ApiException ex) {
                if (Thread.currentThread().isInterrupted()) throw ex;
                partial = true;
                if (failure == null) failure = ex;
                if (!recoverable(ex)) break;
            }
        }
        // A direct lookup may also return fuzzy matches or entrances of a different site.
        boolean exact = named != null && verified.values().stream().anyMatch(item -> named.equals(item.name()));
        List<String> proposed = suggestions;
        var items = verified.values().stream()
                .filter(item -> !exact || named.equals(item.name()))
                .filter(item -> !seen.contains(item.poiId()))
                .filter(item -> prefs.exclude().stream().noneMatch(term -> matches(item, term)))
                .filter(item -> exact || !parents.containsKey(item.poiId())
                        && !FACILITY.matcher(item.name()).find() && !matches(item, "出入口"))
                .sorted(Comparator.comparing((Attraction item) -> !interested(item, prefs))
                        .thenComparing(item -> !proposed.contains(item.name())))
                .toList();
        if (items.isEmpty() && failure != null) throw failure;
        items.forEach(item -> seen.add(item.poiId()));
        String mode = center != null ? "NEARBY" : prefs.active() ? "PERSONALIZED" : "POPULAR";
        var list = new Candidates(in.targetTrip(), in.itineraryVersion(), in.nodeId(), in.city(), center, keyword,
                prefs.exclude(), page, List.copyOf(seen), items, "AMAP", "GCJ-02", null,
                mode, prefs, degraded || partial || next && current.degraded(), more || partial);
        String scope = center != null ? "以" + center.name() + "为中心，距离为直线距离。"
                : (cmd.station() ? "尚未匹配到达站，" : "") + "按" + in.city() + "全城查询。";
        String reply = items.isEmpty() ? (more || partial ? "本页没有匹配，可继续换批或调整条件。"
                : "没有更多匹配，请调整条件。")
                : locating || named != null && !exact || items.stream().map(Attraction::name).distinct().count() < items.size()
                ? "请核对地址，按序号确认地点后继续。" : "以下是高德返回的候选。";
        if (degraded) reply += "已降级为普通地点查询，无法保证兴趣匹配。";
        if (next && current.degraded()) reply += "沿用上一批查询条件，请以核验结果为准。";
        if (partial) reply += "部分地点未能核验，结果可能不完整。";
        reply += "营业时间、交通和游览耗时未知。";
        if (prefs.timeLimitMinutes() != null || prefs.returnStation() != null) reply += "无法保证游完或按时返站。";
        return new Result(in.requestId(), in.targetTrip(), in.itineraryVersion(), in.nodeId(), cmd.action().name(),
                scope + reply, budget.placeCalls, budget.modelCalls, list, List.of(),
                items.stream().map(item -> reason(item, prefs)).toList());
    }

    private static boolean recoverable(ApiException ex) {
        return !Thread.currentThread().isInterrupted() && (ex.code() == ErrorCode.PLACE_SEARCH_TIMEOUT
                || ex.code() == ErrorCode.PLACE_SEARCH_UNAVAILABLE);
    }
}
