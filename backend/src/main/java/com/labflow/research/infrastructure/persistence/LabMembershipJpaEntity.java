package com.labflow.research.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.io.Serializable;
import java.util.Objects;

/** 实验室成员关系的只读映射，供项目权限查询使用。 */
@Entity
@Immutable
@Table(name = "lab_members")
public class LabMembershipJpaEntity {

    @EmbeddedId
    private Key id;

    @Column(nullable = false)
    private boolean active;

    protected LabMembershipJpaEntity() {
    }

    @Embeddable
    public static class Key implements Serializable {
        @Column(name = "lab_id")
        private Long labId;

        @Column(name = "user_id")
        private Long userId;

        protected Key() {
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key key && Objects.equals(labId, key.labId) && Objects.equals(userId, key.userId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(labId, userId);
        }
    }
}
