package dev.akorovai.post.redis;

import dev.akorovai.post.post.PostResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class PostCacheServiceTest {

	private final RedisTemplate<String, PostCache> posts = mock(RedisTemplate.class);
	private final RedisTemplate<String, String> ranking = mock(RedisTemplate.class);
	private final ValueOperations<String, PostCache> postValues = mock(ValueOperations.class);
	private final ZSetOperations<String, String> rankingSet = mock(ZSetOperations.class);
	private final PostCacheService service = new PostCacheService(posts, ranking);

	@BeforeEach
	void setUp() {
		when(posts.opsForValue()).thenReturn(postValues);
		when(ranking.opsForZSet()).thenReturn(rankingSet);
	}

	@Test
	void cachedPostExpiresTogetherWithThePost() {
		PostResponse post = PostResponse.builder()
				.hash("abc123")
				.expiresDate(LocalDateTime.now().plusHours(1))
				.build();

		service.savePost(post, true);

		ArgumentCaptor<Duration> ttl = ArgumentCaptor.forClass(Duration.class);
		verify(postValues).set(eq("abc123"), any(PostCache.class), ttl.capture());
		assertThat(ttl.getValue()).isBetween(Duration.ofMinutes(59), Duration.ofHours(1));
	}

	@Test
	void deletedPostLeavesTheRanking() {
		service.deletePost("abc123");

		verify(posts).delete("abc123");
		verify(rankingSet).remove("POPULAR_POSTS", "abc123");
	}
}
