package com.projectmanager.common;

import jakarta.persistence.*;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class Store {
  @PersistenceContext private EntityManager em;

  public EntityManager em() {
    return em;
  }

  public <T> List<T> list(Class<T> type, String jpql, Object... params) {
    return query(type, jpql, params).getResultList();
  }

  public <T> TypedQuery<T> query(Class<T> type, String jpql, Object... params) {
    TypedQuery<T> q = em.createQuery(jpql, type);
    for (int i = 0; i < params.length; i += 2) q.setParameter((String) params[i], params[i + 1]);
    return q;
  }

  public <T> Optional<T> one(Class<T> type, String jpql, Object... params) {
    return query(type, jpql, params).setMaxResults(1).getResultStream().findFirst();
  }

  public <T> T get(Class<T> type, UUID id) {
    T entity = em.find(type, id);
    if (entity == null) throw ApiException.missing();
    return entity;
  }

  public <T> T lock(Class<T> type, UUID id) {
    T entity = em.find(type, id, LockModeType.PESSIMISTIC_WRITE);
    if (entity == null) throw ApiException.missing();
    em.refresh(entity, LockModeType.PESSIMISTIC_WRITE);
    return entity;
  }

  public <T> T add(T entity) {
    em.persist(entity);
    return entity;
  }

  public void flush() {
    em.flush();
  }
}
