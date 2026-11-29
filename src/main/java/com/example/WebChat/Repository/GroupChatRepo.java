package com.example.WebChat.Repository;

import com.example.WebChat.Entity.GroupChat;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface GroupChatRepo extends JpaRepository<GroupChat, Long> {

    /** Newest group messages of a room first. */
    @Query("""
    SELECT g FROM GroupChat g
    WHERE g.projectData.Project_id = :roomId
    ORDER BY g.id DESC
""")
    List<GroupChat> findRecentByRoom(@Param("roomId") Long roomId, Pageable pageable);
}
