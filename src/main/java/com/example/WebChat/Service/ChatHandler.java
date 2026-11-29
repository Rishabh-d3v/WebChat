package com.example.WebChat.Service;

import com.example.WebChat.Dto.GroupDto;
import com.example.WebChat.Entity.GroupChat;
import com.example.WebChat.Entity.Project_data;
import com.example.WebChat.Entity.Users;
import com.example.WebChat.Repository.GroupChatRepo;
import com.example.WebChat.Repository.ProjectRepo;
import com.example.WebChat.Repository.UserRepo;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Slf4j
@Service
@AllArgsConstructor
public class ChatHandler {

    private final GroupChatRepo groupChatRepo;
    private final UserRepo userRepo;
    private final ProjectRepo projectRepo;


//    public void save(GroupDto groupDto){
//        Users users=userRepo.findByUsername(groupDto.getUsername());
//        Project_data data=projectRepo.findById(groupDto.getProject_id()).orElseGet(()->projectRepo.save(
//                Project_data.builder().Project_id(groupDto.getProject_id())
//                        .creator(users).build()));
//        GroupChat groupChat = GroupChat.builder()
//                .users(users).projectData(data)
//                .message(groupDto.getMessage()).created_at(LocalDateTime.now())
//                .build();
//        groupChatRepo.save(groupChat);
//    }

    /**
     * Persists a group chat message so it can be searched / summarized later (RAG).
     * Failures are logged and swallowed so live broadcasting never breaks because of storage.
     */
    public void saveGroupMessage(String roomId, String username, String content) {
        if (content == null || content.isBlank()) return;
        try {
            Long projectId = Long.parseLong(roomId.strip());
            Users user = userRepo.findByUsername(username);
            Project_data data = projectRepo.findById(projectId).orElseGet(() -> projectRepo.save(
                    Project_data.builder().Project_id(projectId).creator(user).build()));
            groupChatRepo.save(GroupChat.builder()
                    .users(user)
                    .projectData(data)
                    .message(content)
                    .created_at(LocalDateTime.now())
                    .build());
        } catch (NumberFormatException e) {
            log.warn("Not storing group message: room id '{}' is not numeric", roomId);
        } catch (Exception e) {
            log.error("Failed to store group message for room {}", roomId, e);
        }
    }
}
