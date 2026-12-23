package dev.akorovai.post.kafka;

import dev.akorovai.post.aws.StorageService;
import dev.akorovai.post.redis.PostCacheService;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class KafkaConsumerTest {

	private final StorageService storageService = mock(StorageService.class);
	private final PostCacheService postCacheService = mock(PostCacheService.class);
	private final KafkaConsumer consumer = new KafkaConsumer(storageService, postCacheService);

	@Test
	void deletesTheStoredObjectUnderTheKeyItWasSavedWith() {
		consumer.consumeHash("abc123");

		verify(postCacheService).deletePost("abc123");
		verify(storageService).delete("abc123.txt");
	}
}
