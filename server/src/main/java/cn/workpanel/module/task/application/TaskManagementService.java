package cn.workpanel.module.task.application;
import cn.workpanel.core.*;
import cn.workpanel.shared.application.CurrentActors;
import cn.workpanel.module.task.infrastructure.TaskManagementRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;
@Service
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class TaskManagementService {
 private final TaskManagementRepository repository;private final CurrentActors actors;private final Db db;
 public TaskManagementService(TaskManagementRepository repository,CurrentActors actors,Db db){this.repository=repository;this.actors=actors;this.db=db;}
 private Map<String,Object> object(String json){if(json.length()>20000)throw ApiError.bad("INVALID_FILTER","筛选过多");try{var value=db.read(json);if(value==null)throw new IllegalArgumentException();return value;}catch(Exception e){throw ApiError.bad("INVALID_FILTER","筛选格式无效");}}
 public Map<String,Object> page(Actor request,int cursor,int limit,String search,String filters,String dates){Business.page(cursor,limit);if(limit>50)throw ApiError.bad("INVALID_PAGE","每页最多50条");return repository.page(actors.fresh(request),cursor,limit,search,object(filters),object(dates));}
 public Map<String,Object> options(Actor request,String column){return Map.of("items",repository.options(actors.fresh(request),column));}
}
