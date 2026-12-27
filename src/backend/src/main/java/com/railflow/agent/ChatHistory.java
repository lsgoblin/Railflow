package com.railflow.agent;

import com.railflow.agent.mapper.ChatMapper;
import com.railflow.agent.mapper.ChatMapper.*;
import com.railflow.auth.SessionAccess;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import jakarta.servlet.http.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.WebUtils;

/** One message row per exchange. No transaction or session lock spans a Pi or rail call. */
@Service
@Profile("web")
class ChatHistory {
    private final ChatMapper db;
    private final TransactionTemplate tx;
    private final Map<String, AgentTurn> active = new ConcurrentHashMap<>();

    ChatHistory(ChatMapper db, TransactionTemplate tx) { this.db = db; this.tx = tx; }

    static final class Scope implements HttpSessionBindingListener {
        final Long account;
        final String owner;
        final Map<String,Chat> guests = new HashMap<>();
        final Map<String,NavigableMap<Long,Message>> messages = new HashMap<>();
        final Map<UUID,Long> requests = new HashMap<>();
        final Map<UUID,AgentTurn> turns = new HashMap<>();
        volatile boolean expired;
        volatile String current;

        Scope(String owner) {
            this.owner = owner;
            account = owner.startsWith("account:") ? Long.valueOf(owner.substring(8)) : null;
        }

        void check() {
            if (expired) throw new ApiException(ErrorCode.AUTH_REQUIRED);
        }

        synchronized void reserve(UUID request) {
            check();
            long now = System.nanoTime();
            requests.values().removeIf(end -> now - end >= 0);
            if (requests.size() >= 256) throw new ApiException(ErrorCode.AI_BUSY);
            if (requests.putIfAbsent(request, now + TimeUnit.MINUTES.toNanos(30)) != null)
                throw new ApiException(ErrorCode.REQUEST_CONFLICT);
        }

        synchronized void cancel(UUID id) {
            if (!requests.containsKey(id)) reserve(id);
            var turn = turns.get(id);
            if (turn != null) turn.stop("user_cancelled");
        }

        @Override public synchronized void valueUnbound(HttpSessionBindingEvent event) {
            expired = true;
            turns.values().forEach(t -> t.stop("session_expired"));
            guests.clear();
            messages.clear();
        }
    }

    static Scope scope(HttpServletRequest request) {
        var session = request.getSession();
        try {
            synchronized (WebUtils.getSessionMutex(session)) {
                String owner = SessionAccess.sessionOwner(session);
                String expected = request.getHeader("X-RailFlow-Account");
                if (!(owner.startsWith("guest:") ? expected == null || "guest".equals(expected) : owner.equals("account:" + expected)))
                    throw new ApiException(ErrorCode.AUTH_REQUIRED);
                String key = Scope.class.getName();
                if (session.getAttribute(key) instanceof Scope s) {
                    if (!s.owner.equals(owner)) throw new ApiException(ErrorCode.AUTH_REQUIRED);
                    s.check();
                    return s;
                }
                var s = new Scope(owner);
                session.setAttribute(key, s);
                return s;
            }
        } catch (IllegalStateException expired) { throw new ApiException(ErrorCode.AUTH_REQUIRED); }
    }

    private <T> T atomic(Scope s, Supplier<T> action) {
        synchronized (s) {
            s.check();
            return s.account == null ? action.get() : tx.execute(status -> action.get());
        }
    }

    static Item item(Chat c) { return new Item(c.id(), c.version(), c.title(), c.updatedAt()); }
    static ApiException conflict() { return new ApiException(ErrorCode.CHAT_CONFLICT); }

    List<Item> list(Scope s, String query, int offset) {
        return atomic(s, () -> {
            if (s.account != null) return db.list(s.account, query, offset);
            return s.guests.values().stream().filter(c -> query.isEmpty() || c.title()!=null && c.title().contains(query)
                    || s.messages.get(c.id()).values().stream().anyMatch(m -> m.message().contains(query) || m.reply().contains(query)))
                    .sorted(Comparator.comparingLong(Chat::updatedAt).thenComparing(Chat::id).reversed())
                    .skip(offset).limit(31).map(ChatHistory::item).toList();
        });
    }

    private Chat get(Scope s, String id) {
        Chat c = s.account == null ? s.guests.get(id) : db.get(s.account, id);
        if (c == null) throw new ApiException(ErrorCode.NOT_FOUND);
        return c;
    }

    private List<Message> recent(Scope s, String id, long before, int limit) {
        return s.account == null ? s.messages.get(id).headMap(before,false).descendingMap().values().stream().limit(limit).toList()
                : db.recent(s.account,id,before,limit);
    }

    record Page(Chat chat, List<Message> messages) {}
    Page page(Scope s, String id, long before) {
        return atomic(s, () -> new Page(get(s,id), recent(s,id,before,21)));
    }

    Message evidence(Scope s, String id, long base, long seq) {
        return atomic(s, () -> {
            checked(s,id,base);
            if (active.containsKey(id)) throw conflict();
            var rows=recent(s,id,seq+1,1);
            if (rows.isEmpty() || rows.get(0).seq()!=seq || !rows.get(0).outcome().equals("result"))
                throw new ApiException(ErrorCode.NOT_FOUND);
            return rows.get(0);
        });
    }

    void checkRefresh(Scope s,String id,long base) {
        atomic(s, () -> checked(s,id,base));
    }

    Item inventory(Scope s,String id,long base,Message old,String evidence) {
        return atomic(s, () -> {
            Chat c=checked(s,id,base);
            var next=update(s,c,c.title(),c.memory());
            var m=new Message(old.seq(),old.sentAt(),old.message(),old.reply(),old.outcome(),evidence);
            if (s.account==null) s.messages.get(id).put(m.seq(),m);
            else if (db.replace(s.account,id,m)!=1) throw conflict();
            return item(next);
        });
    }

    private Chat insert(Scope s, String id) {
        var c = new Chat(id,1,null,System.currentTimeMillis(),"{}");
        if (s.account != null) db.insert(s.account,c);
        else {
            if (s.guests.size() >= 8) throw new ApiException(ErrorCode.CHAT_CONFLICT,"访客最多保留 8 个会话，请先删除不需要的会话");
            s.guests.put(id,c);
            s.messages.put(id,new TreeMap<>());
        }
        return c;
    }

    Item create(Scope s) {
        var chat = atomic(s, () -> insert(s,UUID.randomUUID().toString()));
        s.current = chat.id();
        return item(chat);
    }

    private Chat update(Scope s, Chat c, String title, String memory) {
        var next = new Chat(c.id(), c.version()+1,title,System.currentTimeMillis(),memory);
        if (s.account == null) s.guests.put(c.id(),next);
        else if (db.update(s.account,next,c.version()) != 1) throw conflict();
        return next;
    }

    private Chat checked(Scope s, String id, long base) {
        Chat c = get(s,id);
        if (base != c.version()) throw conflict();
        return c;
    }

    Item rename(Scope s, String id, long base, String title) {
        return atomic(s, () -> {
            var c = checked(s,id,base);
            if (active.containsKey(id)) throw conflict();
            return item(update(s,c,title,c.memory()));
        });
    }

    void delete(Scope s, String id, long base) {
        atomic(s, () -> {
            checked(s,id,base);
            if (s.account == null) {
                s.guests.remove(id);
                s.messages.remove(id);
            } else {
                if (db.delete(s.account,id,base) != 1) throw conflict();
                db.clear(s.account,id);
            }
            return null;
        });
        if (id.equals(s.current)) s.current = null;
        var pending = active.get(id);
        if (pending != null && pending.owner.equals(s.owner)) pending.stop("deleted");
    }

    record Round(Chat chat, Message user, List<Message> recent) {}
    Round begin(Scope s, AgentTurn turn, Long base, String message) {
        String id = turn.conversationId.toString();
        synchronized (s) {
            s.reserve(turn.requestId);
            s.turns.put(turn.requestId,turn);
        }
        try {
            Round round = atomic(s, () -> {
                Chat c = base == null ? insert(s,id) : get(s,id);
                if (active.putIfAbsent(id,turn) != null) throw new ApiException(ErrorCode.REQUEST_CONFLICT,"会话正在处理中");
                if (base != null && c.version()!=base) throw conflict();
                var previous = recent(s,id,Long.MAX_VALUE,8);
                if (s.account == null && previous.size()>0 && s.messages.get(id).size()>=100)
                    throw new ApiException(ErrorCode.CHAT_CONFLICT,"访客对话已满，请新建会话");
                String title = c.title() == null ? message.substring(0,message.offsetByCodePoints(0,Math.min(32,message.codePointCount(0,message.length())))) : c.title();
                Chat next = update(s,c,title,c.memory());
                // A crash leaves a visible interruption, never a command to replay.
                var m = new Message(next.version(),next.updatedAt(),message,"本轮已中断，未更新任务。","interrupted","{}");
                if (s.account == null) s.messages.get(id).put(m.seq(),m);
                else db.append(s.account,id,m);
                return new Round(next,m,previous);
            });
            s.current = id;
            return round;
        } catch (RuntimeException ex) {
            release(s,turn);
            throw ex;
        }
    }

    void release(Scope s, AgentTurn turn) {
        active.remove(turn.conversationId.toString(),turn);
        synchronized (s) { s.turns.remove(turn.requestId,turn); }
    }

    Item finish(Scope s, Round round, AgentTurn turn, String outcome, String reply, String evidence, String memory) {
        return atomic(s, () -> {
            var c = checked(s,round.chat.id(),round.chat.version());
            if ("result".equals(outcome)) turn.check();
            var m = round.user;
            var completed = new Message(m.seq(),m.sentAt(),m.message(),reply,outcome,evidence);
            // Only a successful result changes task state. Failure completes the placeholder at its current version.
            var next = "result".equals(outcome) ? update(s,c,c.title(),memory) : c;
            if (s.account == null) s.messages.get(c.id()).put(m.seq(),completed);
            else if (db.replace(s.account,c.id(),completed)!=1) throw conflict();
            return item(next);
        });
    }
}
