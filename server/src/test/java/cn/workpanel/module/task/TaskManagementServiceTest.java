package cn.workpanel.module.task;

import cn.workpanel.core.*;
import cn.workpanel.module.task.application.TaskManagementService;
import cn.workpanel.module.task.infrastructure.TaskManagementRepository;
import cn.workpanel.shared.application.CurrentActors;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TaskManagementServiceTest {
    final TaskManagementRepository repository=mock(TaskManagementRepository.class);
    final CurrentActors actors=mock(CurrentActors.class);
    final Db db=mock(Db.class);
    final TaskManagementService service=new TaskManagementService(repository,actors,db);
    @Test void oversizedPagesAndMalformedObjectsNeverReachRepository() {
        assertThrows(ApiError.class,()->service.page(null,0,51,"","{}","{}"));
        when(db.read("null")).thenReturn(null);
        var error=assertThrows(ApiError.class,()->service.page(null,0,50,"","null","{}"));
        assertEquals("INVALID_FILTER",error.code);
        assertThrows(ApiError.class,()->service.page(null,0,50,"","x".repeat(20001),"{}"));
        verifyNoInteractions(repository);
    }
    @Test void validObjectsUseFreshIdentityAndForwardCurrentPageOnly() {
        when(db.read("{}")).thenReturn(Map.of());
        when(repository.page(null,50,50,"关键词",Map.of(),Map.of())).thenReturn(Map.of("total",0));
        assertEquals(Map.of("total",0),service.page(null,50,50,"关键词","{}","{}"));
        verify(actors).fresh((Actor)null);
        verify(repository).page(null,50,50,"关键词",Map.of(),Map.of());
    }
}
