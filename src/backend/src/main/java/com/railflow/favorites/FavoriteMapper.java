package com.railflow.favorites;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

// Deliberately outside MapperScan. Only synthetic tests register this mapper.
public interface FavoriteMapper {
    record Row(String poiId, String cityId, LocalDateTime createdAt) {}
    record Count(String cityId, long count) {}

    String FIELDS = "poi_id, city_id, created_at";
    String OWNED = " WHERE user_id=#{owner} AND poi_id=#{id}";

    @Select("SELECT " + FIELDS + " FROM attraction_favorite" + OWNED)
    Row find(@Param("owner") long owner, @Param("id") String id);

    @Select("""
            <script>
            SELECT poi_id, city_id, created_at FROM attraction_favorite WHERE user_id=#{owner}
            <if test="city != null">AND city_id=#{city}</if>
            <if test="time != null">
              AND (created_at &lt; #{time} OR (created_at=#{time} AND poi_id &lt; #{id}))
            </if>
            ORDER BY created_at DESC, poi_id DESC LIMIT #{limit}
            </script>
            """)
    List<Row> page(@Param("owner") long owner, @Param("city") String city,
                   @Param("time") LocalDateTime time, @Param("id") String id, @Param("limit") int limit);

    @Select("SELECT city_id, COUNT(*) FROM attraction_favorite WHERE user_id=#{owner} GROUP BY city_id ORDER BY city_id")
    List<Count> counts(@Param("owner") long owner);

    @Select("""
            <script>
            SELECT poi_id FROM attraction_favorite WHERE user_id=#{owner} AND poi_id IN
            <foreach collection="ids" item="id" open="(" close=")" separator=",">#{id}</foreach>
            </script>
            """)
    List<String> status(@Param("owner") long owner, @Param("ids") List<String> ids);

    @Insert("INSERT INTO attraction_favorite(user_id,poi_id,city_id,created_at) VALUES(#{owner},#{id},#{city},UTC_TIMESTAMP(3))")
    void insert(@Param("owner") long owner, @Param("id") String id, @Param("city") String city);

    @Delete("DELETE FROM attraction_favorite" + OWNED)
    void delete(@Param("owner") long owner, @Param("id") String id);
}
