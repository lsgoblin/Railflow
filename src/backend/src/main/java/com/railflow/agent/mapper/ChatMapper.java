package com.railflow.agent.mapper;

import java.util.List;
import org.apache.ibatis.annotations.*;

public interface ChatMapper {
    record Chat(String id, long version, String title, long updatedAt, String memory) {}
    record Item(String id, long version, String title, long updatedAt) {}
    record Message(long seq, long sentAt, String message, String reply, String outcome, String evidence) {}

    @Select("""
        SELECT id,version,title,updated_at FROM agent_chat c WHERE owner_id=#{owner}
        AND (#{query}='' OR LOCATE(#{query},title)>0 OR EXISTS (
          SELECT 1 FROM agent_message m WHERE m.owner_id=c.owner_id AND m.chat_id=c.id
          AND (LOCATE(#{query},message)>0 OR LOCATE(#{query},reply)>0)))
        ORDER BY updated_at DESC,id DESC LIMIT 31 OFFSET #{offset}
        """)
    List<Item> list(long owner, String query, int offset);

    @Select("SELECT id,version,title,updated_at,memory FROM agent_chat WHERE owner_id=#{owner} AND id=#{id}")
    Chat get(long owner, String id);

    @Insert("INSERT INTO agent_chat VALUES(#{owner},#{c.id},#{c.version},#{c.title},#{c.updatedAt},#{c.memory})")
    void insert(long owner, Chat c);

    @Update("""
        UPDATE agent_chat SET version=#{c.version},title=#{c.title},updated_at=#{c.updatedAt},memory=#{c.memory}
        WHERE owner_id=#{owner} AND id=#{c.id} AND version=#{base}
        """)
    int update(long owner, Chat c, long base);

    @Delete("DELETE FROM agent_chat WHERE owner_id=#{owner} AND id=#{id} AND version=#{base}")
    int delete(long owner, String id, long base);

    @Delete("DELETE FROM agent_message WHERE owner_id=#{owner} AND chat_id=#{id}")
    void clear(long owner, String id);

    @Select("""
        SELECT seq,sent_at,message,reply,outcome,evidence FROM agent_message
        WHERE owner_id=#{owner} AND chat_id=#{id} AND seq<#{before} ORDER BY seq DESC LIMIT #{limit}
        """)
    List<Message> recent(long owner, String id, long before, int limit);

    @Insert("INSERT INTO agent_message VALUES(#{owner},#{id},#{m.seq},#{m.sentAt},#{m.message},#{m.reply},#{m.outcome},#{m.evidence})")
    void append(long owner, String id, Message m);

    @Update("""
        UPDATE agent_message SET reply=#{m.reply},outcome=#{m.outcome},evidence=#{m.evidence}
        WHERE owner_id=#{owner} AND chat_id=#{id} AND seq=#{m.seq}
        """)
    int replace(long owner, String id, Message m);
}
