package com.railflow.agent;

import com.fasterxml.jackson.databind.*;
import com.railflow.auth.Accounts;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest
@ActiveProfiles("web")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named="RAILFLOW_TEST_CHATS",matches="1")
class ChatDatabaseTest {
    @Autowired MockMvc mvc;
    @Autowired Accounts accounts;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @MockBean AgentModel model;
    @MockBean PiProcessManager processes;
    @MockBean com.railflow.rail.AgentInventory inventory;
    static final String API = "/api/agent/chats";
    final List<Long> owners = new ArrayList<>();
    final String secret = UUID.randomUUID().toString();
    record User(MockHttpSession session,String id) {}
    record Response(int status,JsonNode body) {}

    @BeforeEach void guard() {
        assertEquals("railflow_mvp_test",db.queryForObject("SELECT DATABASE()",String.class));
    }
    @AfterEach void clean() {
        for (long id:owners) {
            db.update("DELETE FROM agent_message WHERE owner_id=?",id);
            db.update("DELETE FROM agent_chat WHERE owner_id=?",id);
            db.update("DELETE FROM railflow_account WHERE id=?",id);
        }
    }
    String createUser() {
        var name = "agent"+UUID.randomUUID().toString().substring(0,8);
        accounts.create(name,secret);
        owners.add(db.queryForObject("SELECT id FROM railflow_account WHERE login_name=?",Long.class,name));
        return name;
    }
    User login(String name, MockHttpSession old) throws Exception {
        var r = mvc.perform(post("/api/auth/login").session(old).header("Origin","http://localhost")
                .contentType("application/json").content(json.writeValueAsBytes(Map.of("account",name,"password",secret)))).andReturn();
        assertEquals(200,r.getResponse().getStatus());
        return new User((MockHttpSession)r.getRequest().getSession(false),json.readTree(r.getResponse().getContentAsByteArray()).path("id").asText());
    }
    Response call(User u, MockHttpServletRequestBuilder request) {
        try {
            var r = mvc.perform(request.session(u.session).header("Origin","http://localhost")
                    .header("X-RailFlow-Account",u.id).contentType("application/json")).andReturn().getResponse();
            return new Response(r.getStatus(),json.readTree(r.getContentAsByteArray()));
        } catch(Exception e) { throw new AssertionError(e); }
    }
    JsonNode ok(User u, MockHttpServletRequestBuilder request) {
        var r=call(u,request);
        assertEquals(200,r.status,()->r.body.toString());
        return r.body;
    }
    MockHttpServletRequestBuilder turn(String id,int base) {
        return post("/api/agent/turns").content(json.createObjectNode().put("conversationId",id).put("baseVersion",base)
                .put("routeVersion",0).put("requestId",UUID.randomUUID().toString()).put("message","厦门经福州去杭州").toString());
    }

    @Test @Timeout(20) void deleteDuringPiAndStockRevokesFurtherDispatchAndNeverResurrects() throws Exception {
        var name=createUser();
        var device=login(name,new MockHttpSession());
        var other=login(name,new MockHttpSession());
        when(model.configured()).thenReturn(true);
        var rpc=mock(PiRpcClient.class);
        when(processes.start(any(),any(),any())).thenReturn(rpc);
        var entered=new CountDownLatch(1);
        var aborted=new CountDownLatch(1);
        doAnswer(inv->{ aborted.countDown(); return null; }).when(rpc).abort();
        when(rpc.prompt(any(),any())).thenAnswer(inv->{
            entered.countDown();
            assertTrue(aborted.await(5,TimeUnit.SECONDS));
            return "{\"reply\":\"请问哪天出发？\"}";
        });
        String id=ok(device,post(API)).get("id").asText();
        var pending=CompletableFuture.supplyAsync(()->call(device,turn(id,1)));
        assertTrue(entered.await(5,TimeUnit.SECONDS));
        assertEquals(204,call(other,delete(API+"/"+id+"?baseVersion=2")).status);
        pending.get(5,TimeUnit.SECONDS);
        verify(rpc).abort();
        assertEquals(404,call(device,get(API+"/"+id)).status);
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM agent_message WHERE chat_id=?",Integer.class,id));

        String second=ok(device,post(API)).get("id").asText();
        db.update("INSERT INTO agent_message VALUES(?,?,1,1,'test','test','result',?)",device.id,second,"{\"batch\":1}");
        var first=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var dispatched=new java.util.concurrent.atomic.AtomicInteger();
        doAnswer(inv->{
            Runnable guard=inv.getArgument(3);
            guard.run(); dispatched.incrementAndGet(); first.countDown();
            assertTrue(release.await(5,TimeUnit.SECONDS));
            guard.run(); dispatched.incrementAndGet(); return null;
        }).when(inventory).refresh(any(),isNull(),isNull(),any(),any());
        var refresh=CompletableFuture.supplyAsync(()->call(device,post(API+"/"+second+"/batches/1/tickets").content("{\"baseVersion\":1}")));
        assertTrue(first.await(5,TimeUnit.SECONDS));
        try { assertEquals(204,call(other,delete(API+"/"+second+"?baseVersion=1")).status); }
        finally { release.countDown(); }
        assertEquals(404,refresh.get(5,TimeUnit.SECONDS).status);
        assertEquals(1,dispatched.get());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM agent_message WHERE chat_id=?",Integer.class,second));
    }

    @Test void guestLoginReloginSearchRaceAndDelete() throws Exception {
        var guest = new User(new MockHttpSession(),"guest");
        String temp = ok(guest,post(API)).get("id").asText();
        assertEquals(temp,ok(guest,get(API)).at("/items/0/id").asText());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM agent_chat WHERE id=?",Integer.class,temp));
        String name="chat_" + UUID.randomUUID().toString().substring(0, 24);
        var registration = call(guest, post("/api/auth/register").content(json.writeValueAsBytes(Map.of("account",name,"password",secret))));
        assertEquals(201, registration.status);
        owners.add(db.queryForObject("SELECT id FROM railflow_account WHERE login_name=?",Long.class,name));
        assertEquals(temp,ok(guest,get(API)).at("/items/0/id").asText());
        var a=login(name,guest.session);
        assertTrue(guest.session.isInvalid());
        assertEquals(404,call(a,get(API+"/"+temp)).status);
        String id=ok(a,post(API)).get("id").asText();
        String path=API+"/"+id;
        var other=login(createUser(),new MockHttpSession());
        assertTrue(ok(other,get(API)).get("items").isEmpty());
        assertEquals(404,call(other,get(path)).status);
        assertEquals(404,call(other,delete(path+"?baseVersion=1")).status);
        assertEquals(401,call(new User(other.session,a.id),get(API)).status);
        var rpc=mock(PiRpcClient.class);
        when(model.configured()).thenReturn(true);
        when(processes.start(any(),any(),any())).thenReturn(rpc);
        when(rpc.prompt(any(),any())).thenReturn("{\"changes\":{\"origin\":\"厦门\",\"destination\":\"杭州\"},\"reply\":\"打算哪天走？\"}");
        assertEquals(200,call(a,turn(id,1)).status);
        assertEquals("厦门经福州去杭州",ok(a,get(path)).at("/item/title").asText());
        assertEquals(204,call(a,post("/api/auth/logout")).status);
        var b=login(name,new MockHttpSession());
        var c=login(name,new MockHttpSession());
        assertEquals("result",ok(b,get(path)).at("/messages/0/outcome").asText());
        assertEquals("杭州",ok(b,get(path)).at("/task/destination").asText());
        var start=new CountDownLatch(1);
        var futures=List.of(b,c).stream().map(user -> CompletableFuture.supplyAsync(()->{
            try { start.await(); } catch(InterruptedException e) {throw new AssertionError(e);}
            return call(user,patch(path).content("{\"baseVersion\":3,\"title\":\"短途游\"}")).status;
        })).toList();
        start.countDown();
        assertEquals(List.of(200,409),futures.stream().map(CompletableFuture::join).sorted().toList());
        assertEquals(409,call(b,turn(id,3)).status);
        assertEquals(id,ok(c,get(API).param("q","福州")).at("/items/0/id").asText());
        assertEquals(id,ok(c,get(API).param("q","短途")).at("/items/0/id").asText());
        assertEquals(200,call(c,turn(id,4)).status);
        assertEquals("短途游",ok(b,get(path)).at("/item/title").asText());
        assertEquals(409,call(b,delete(path+"?baseVersion=4")).status);
        assertEquals(204,call(c,delete(path+"?baseVersion=6")).status);
        assertEquals(404,call(b,get(path)).status);
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM agent_message WHERE chat_id=?",Integer.class,id));
    }
}
