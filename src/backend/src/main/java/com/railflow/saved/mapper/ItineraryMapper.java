package com.railflow.saved.mapper;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

public interface ItineraryMapper {
    record Summary(String id, long version, String name, String route, String departureDate, LocalDateTime updatedAt) {}
    record Row(String id, long version, String name, String route, String departureDate, LocalDateTime updatedAt,
               String snapshot) {}
    record Receipt(String fingerprint, String receipt) {}

    String FIELDS = "id, version, name, route, departure_date, updated_at";
    String OWNED = " WHERE owner_id=#{owner} AND id=#{id}";
    String CURRENT = OWNED + " AND version=#{version}";

    @Select("<script>SELECT " + FIELDS + " FROM saved_itinerary WHERE owner_id=#{owner}"
            + "<if test='time != null'> AND (updated_at &lt; #{time} OR (updated_at=#{time} AND id &lt; #{id}))</if>"
            + " ORDER BY updated_at DESC, id DESC LIMIT 21</script>")
    List<Summary> page(@Param("owner") long owner, @Param("time") LocalDateTime time, @Param("id") String id);

    @Select("SELECT " + FIELDS + ", snapshot FROM saved_itinerary" + OWNED)
    Row open(@Param("owner") long owner, @Param("id") String id);

    @Select("SELECT " + FIELDS + " FROM saved_itinerary" + OWNED + " FOR UPDATE")
    Summary current(@Param("owner") long owner, @Param("id") String id);

    @Insert("INSERT INTO saved_itinerary(owner_id,id,version,name,route,departure_date,updated_at,snapshot) "
            + "VALUES(#{owner},#{id},1,#{route},#{route},#{date},UTC_TIMESTAMP(3),#{snapshot})")
    void create(@Param("owner") long owner, @Param("id") String id, @Param("route") String route,
                @Param("date") String date, @Param("snapshot") String snapshot);

    @Update("UPDATE saved_itinerary SET snapshot=#{snapshot},route=#{route},departure_date=#{date},"
            + "version=version+1,updated_at=UTC_TIMESTAMP(3)" + CURRENT)
    int save(@Param("owner") long owner, @Param("id") String id, @Param("version") long version,
             @Param("route") String route, @Param("date") String date, @Param("snapshot") String snapshot);

    @Update("UPDATE saved_itinerary SET name=#{name},version=version+1,updated_at=UTC_TIMESTAMP(3)" + CURRENT)
    int rename(@Param("owner") long owner, @Param("id") String id, @Param("version") long version,
               @Param("name") String name);

    @Delete("DELETE FROM saved_itinerary" + CURRENT)
    int delete(@Param("owner") long owner, @Param("id") String id, @Param("version") long version);

    @Insert("INSERT INTO itinerary_request(owner_id,id,fingerprint) VALUES(#{owner},#{id},#{hash}) "
            + "ON DUPLICATE KEY UPDATE id=id")
    void reserve(@Param("owner") long owner, @Param("id") String id, @Param("hash") String hash);

    @Select("SELECT fingerprint,receipt FROM itinerary_request" + OWNED)
    Receipt lookup(@Param("owner") long owner, @Param("id") String id);

    @Update("UPDATE itinerary_request SET receipt=#{receipt}" + OWNED)
    void finish(@Param("owner") long owner, @Param("id") String id, @Param("receipt") String receipt);
}
