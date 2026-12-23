package dev.akorovai.post.kafka;

import dev.akorovai.post.aws.StorageService;
import dev.akorovai.post.redis.PostCacheService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor(onConstructor = @__(@Autowired))
public class KafkaConsumer {
	private final StorageService storageService;
	private final PostCacheService postCacheService;
	@KafkaListener(topics = "delete-posts-topic", groupId = "postGroup")
	public void consumeHash(String hash){
		log.info("Consumed hash: {}", hash);

		postCacheService.deletePost(hash);
		log.info("Deleted post from cache with hash: {}", hash);

		storageService.delete(hash + ".txt");
		log.info("Deleted post content from S3 with hash: {}", hash);

	}
}
