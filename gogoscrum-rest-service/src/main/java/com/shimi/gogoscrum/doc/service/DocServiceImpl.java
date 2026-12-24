package com.shimi.gogoscrum.doc.service;

import com.shimi.gogoscrum.common.service.BaseServiceImpl;
import com.shimi.gogoscrum.doc.model.Doc;
import com.shimi.gogoscrum.doc.model.DocFilter;
import com.shimi.gogoscrum.doc.repository.DocRepository;
import com.shimi.gogoscrum.doc.repository.DocSpecs;
import com.shimi.gogoscrum.project.service.ProjectService;
import com.shimi.gogoscrum.project.utils.ProjectMemberUtils;
import com.shimi.gogoscrum.user.model.User;
import com.shimi.gsf.core.exception.BadRequestException;
import com.shimi.gsf.core.exception.BaseServiceException;
import com.shimi.gsf.core.exception.ErrorCode;
import com.shimi.gsf.core.model.EntityQueryResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

@Service
public class DocServiceImpl extends BaseServiceImpl<Doc, DocFilter> implements DocService {
    @Autowired
    private DocRepository repository;
    @Autowired private com.shimi.gogoscrum.delivery.Delivery d;

    @Autowired
    private ProjectService projectService;

    @Override
    protected DocRepository getRepository() {
        return repository;
    }

    @Override
    public Doc get(Long id) {
        Doc doc = super.get(id);

        // Anyone (including unauthenticated users) can access a public doc
        if (doc.getPublicAccess()) {
            return doc;
        }

        // Only admin and project member can access a private doc
        User currentUser = getCurrentUser();

        if (currentUser == null) {
            throw new BaseServiceException(ErrorCode.USER_UNAUTHORIZED,
                    "Unauthorized user cannot access private document"
                    , HttpStatus.UNAUTHORIZED);
        }

        if (!currentUser.isAdmin() && doc.getProjectId() != null) {
            ProjectMemberUtils.checkMember(projectService.get(doc.getProjectId()), currentUser);
        }

        return doc;
    }

    @Override
    public Doc updatePublicAccess(Long id, Boolean publicAccess) {
        Doc existingDoc = this.get(id);
        checkEditor(existingDoc);
        existingDoc.setPublicAccess(publicAccess);
        return this.update(id, existingDoc);
    }

    @Override
    public EntityQueryResult<Doc> search(DocFilter filter) {
        Long projectId = filter.getProjectId();
        User currentUser = getCurrentUser();

        if (!currentUser.isAdmin()) {
            if (projectId != null) {
                ProjectMemberUtils.checkMember(projectService.get(projectId), currentUser);
            } else {
                throw new BadRequestException("Project ID is required for doc search.");
            }
        }

        return super.search(filter);
    }

    @Override
    protected Specification<Doc> toSpec(DocFilter filter) {
        Specification<Doc> querySpec = null;

        if (filter.getProjectId() != null) {
            querySpec = DocSpecs.projectIdEqual(filter.getProjectId());
        }

        // Creator IDs has a higher priority over Creator ID
        if (!CollectionUtils.isEmpty(filter.getCreators())) {
            Specification<Doc> creatorIdIn = DocSpecs.creatorIdIn(filter.getCreators());
            querySpec = Objects.isNull(querySpec) ? creatorIdIn : querySpec.and(creatorIdIn);
        } else if (filter.getCreatorId() != null) {
            Specification<Doc> creatorIdEqual = DocSpecs.creatorIdEquals(filter.getCreatorId());
            querySpec = Objects.isNull(querySpec) ? creatorIdEqual : querySpec.and(creatorIdEqual);
        }

        if (StringUtils.hasText(filter.getKeyword())) {
            Specification<Doc> nameLike = DocSpecs.nameLike(filter.getKeyword());
            querySpec = Objects.isNull(querySpec) ? nameLike : querySpec.and(nameLike);
        }

        if (filter.getPublicAccess() != null) {
            Specification<Doc> publicAccessEqual = DocSpecs.publicAccessEqual(filter.getPublicAccess());
            querySpec = querySpec == null ? publicAccessEqual : querySpec.and(publicAccessEqual);
        }

        if(filter.getCategoryId()!=null)querySpec=Specification.where(querySpec).and((r,q,b)->b.equal(r.get("categoryId"),filter.getCategoryId()));
        return querySpec;
    }

    @Autowired private com.shimi.gogoscrum.delivery.KnowledgeApi knowledge;

    private void checkEditor(Doc doc) {
        knowledge.checkEditor(doc.getProjectId(), doc.getCreatedBy() == null ? null : doc.getCreatedBy().getId());
    }

    private void validateFolder(Doc doc){
      if(doc.getFolderId()==null&&doc.getCategoryId()!=null)
        doc.setFolderId(d.db.queryForObject("SELECT folder_id FROM doc_category WHERE project_id=? AND id=?",Long.class,doc.getProjectId(),doc.getCategoryId()));
      knowledge.folder(doc.getProjectId(),doc.getFolderId(),null);
    }

    @Override
    protected void beforeCreate(Doc doc) {
        d.same("doc_category",doc.getProjectId(),doc.getCategoryId());
        validateFolder(doc);
        doc.setSize(calculateContentSize(doc.getContent()));
        ProjectMemberUtils.checkDeveloper(projectService.get(doc.getProjectId()), getCurrentUser());
    }

    @Override
    protected void beforeUpdate(Long id, Doc existingEntity, Doc newEntity) {
        checkEditor(existingEntity);
        if(!Objects.equals(newEntity.getRevision(),existingEntity.getRevision())) throw com.shimi.gogoscrum.delivery.Delivery.conflict();
        newEntity.setProjectId(existingEntity.getProjectId());
        d.same("doc_category",existingEntity.getProjectId(),newEntity.getCategoryId());
        validateFolder(newEntity);
        newEntity.setSize(calculateContentSize(newEntity.getContent()));
    }

    private long calculateContentSize(String content) {
        return content == null ? 0L : content.getBytes(StandardCharsets.UTF_8).length;
    }

    @Override
    protected void beforeDelete(Doc doc) {
        checkEditor(doc);
    }
}
