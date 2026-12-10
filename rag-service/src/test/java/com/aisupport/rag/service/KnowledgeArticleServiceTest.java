package com.aisupport.rag.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.aisupport.rag.dto.KnowledgeArticleDTO;
import com.aisupport.rag.entity.EmbeddingStatus;
import com.aisupport.rag.entity.KnowledgeArticle;
import com.aisupport.rag.entity.KnowledgeArticleStatus;
import com.aisupport.rag.mapper.KnowledgeArticleMapper;
import com.aisupport.rag.repository.KnowledgeArticleRepository;

@ExtendWith(MockitoExtension.class)
class KnowledgeArticleServiceTest {

    @Mock
    private KnowledgeArticleRepository repository;
    @Mock
    private KnowledgeArticleMapper mapper;
    @Mock
    private KnowledgeEmbeddingService embeddingService;

    private KnowledgeArticleService service;

    @BeforeEach
    void setUp() {
        service = new KnowledgeArticleService(repository, mapper, embeddingService);
    }

    @Test
    void updateArticle_whenContentChanges_shouldDeleteStaleVectorChunksAndMarkPending() {
        KnowledgeArticle existing = new KnowledgeArticle();
        existing.setId(10L);
        existing.setTitle("Old Title");
        existing.setContent("Old Content");
        existing.setEmbeddingStatus(EmbeddingStatus.READY);
        existing.setStatus(KnowledgeArticleStatus.PUBLISHED);

        KnowledgeArticleDTO update = new KnowledgeArticleDTO();
        update.setContent("New Content");

        when(repository.findById(10L)).thenReturn(Optional.of(existing));
        when(repository.save(any(KnowledgeArticle.class))).thenAnswer(inv -> inv.getArgument(0));
        when(mapper.toDto(any(KnowledgeArticle.class))).thenReturn(new KnowledgeArticleDTO());

        service.updateArticle(10L, update);

        verify(embeddingService).deleteVectorChunks(10L);
        assertThat(existing.getEmbeddingStatus()).isEqualTo(EmbeddingStatus.PENDING);
    }

    @Test
    void updateArticle_whenOnlyMetadataChanges_shouldNotDeleteVectorChunks() {
        KnowledgeArticle existing = new KnowledgeArticle();
        existing.setId(10L);
        existing.setTitle("Same Title");
        existing.setContent("Same Content");
        existing.setCategory("Billing");
        existing.setEmbeddingStatus(EmbeddingStatus.READY);
        existing.setStatus(KnowledgeArticleStatus.PUBLISHED);

        KnowledgeArticleDTO update = new KnowledgeArticleDTO();
        update.setCategory("Account");

        when(repository.findById(10L)).thenReturn(Optional.of(existing));
        when(repository.save(any(KnowledgeArticle.class))).thenAnswer(inv -> inv.getArgument(0));
        when(mapper.toDto(any(KnowledgeArticle.class))).thenReturn(new KnowledgeArticleDTO());

        service.updateArticle(10L, update);

        verify(embeddingService, never()).deleteVectorChunks(10L);
        assertThat(existing.getEmbeddingStatus()).isEqualTo(EmbeddingStatus.READY);
    }
}
