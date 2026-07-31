package com.medicinesystem.health;

import com.medicinesystem.health.mapper.UserHealthProfileMapper;
import org.springframework.stereotype.Service;
import java.util.List;

@Service
public class UserHealthProfileService {

    private final UserHealthProfileMapper mapper;

    public UserHealthProfileService(UserHealthProfileMapper mapper) {
        this.mapper = mapper;
    }

    public UserHealthProfile getOrCreateProfile(String userId, String userName, String role) {
        UserHealthProfile profile = mapper.selectByUserId(userId);
        if (profile == null) {
            profile = new UserHealthProfile();
            profile.setUserId(userId);
            profile.setUserName(userName);
            profile.setRole(role != null ? role : "PATIENT");
            profile.setSymptomsHistory("");
            profile.setSyndromesHistory("");
            profile.setRecommendedArticles("");
            mapper.insert(profile);
        }
        mapper.update(profile);
        return profile;
    }

    public void createProfile(UserHealthProfile profile) {
        mapper.insert(profile);
    }

    public void addSymptom(String userId, String symptom) {
        UserHealthProfile profile = mapper.selectByUserId(userId);
        if (profile != null) {
            String clean = symptom.replace("\"", "").trim();
            String history = profile.getSymptomsHistory();
            if (history == null || history.isEmpty()) {
                history = clean;
            } else if (!history.contains(clean)) {
                history += "," + clean;
            }
            profile.setSymptomsHistory(history);
            mapper.update(profile);
        }
    }

    public void addSyndrome(String userId, String syndrome) {
        UserHealthProfile profile = mapper.selectByUserId(userId);
        if (profile != null) {
            String clean = syndrome.replace("\"", "").trim();
            String history = profile.getSyndromesHistory();
            if (history == null || history.isEmpty()) {
                history = clean;
            } else if (!history.contains(clean)) {
                history += "," + clean;
            }
            profile.setSyndromesHistory(history);
            mapper.update(profile);
        }
    }

    public UserHealthProfile getProfile(String userId) {
        return mapper.selectByUserId(userId);
    }

    public List<UserHealthProfile> getAllProfiles(int limit) {
        return mapper.selectAll(limit);
    }

    public List<UserHealthProfile> getPatients(int limit) {
        return mapper.selectByRole("PATIENT", limit);
    }

    public void deleteProfile(Long id) {
        mapper.deleteById(id);
    }

    public void updateUserName(String userId, String userName) {
        UserHealthProfile profile = mapper.selectByUserId(userId);
        if (profile != null) {
            profile.setUserName(userName);
            mapper.update(profile);
        }
    }
}