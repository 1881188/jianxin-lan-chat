package com.team.chat.repository;

import com.team.chat.common.exception.DatabaseOperationException;
import java.util.List;
import java.util.Optional;

/** Common persistence contract. Missing records return Optional.empty or false. */
public interface Repository<T, ID> {
    T save(T entity) throws DatabaseOperationException;
    Optional<T> findById(ID id) throws DatabaseOperationException;
    List<T> findAll() throws DatabaseOperationException;
    T update(T entity) throws DatabaseOperationException;
    boolean delete(ID id) throws DatabaseOperationException;
}
