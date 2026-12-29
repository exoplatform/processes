/*
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License
 * as published by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <gnu.org/licenses>.
 */
package org.exoplatform.processes.job;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import org.exoplatform.processes.service.RequestFolderService;

/**
 * Gives the works on the request folders the threads that run them right after
 * the change that calls for them; one it can't take waits for the job.
 */
@Configuration
public class RequestFolderExecutorConfiguration {

  private static final int THREADS        = 2;

  private static final int QUEUE_CAPACITY = 10000;

  /**
   * @param requestFolderService submits the works
   * @return the executor
   */
  @Bean
  public ThreadPoolTaskExecutor processesRequestFolderExecutor(RequestFolderService requestFolderService) {
    ThreadPoolTaskExecutor executor = newExecutor(THREADS, "processes-request-folders-");
    requestFolderService.setExecutor(executor);
    return executor;
  }

  /**
   * @param requestFolderService submits the works to record
   * @return the executor that records the works, which never waits behind one
   */
  @Bean
  public ThreadPoolTaskExecutor processesRepairInsertExecutor(RequestFolderService requestFolderService) {
    ThreadPoolTaskExecutor executor = newExecutor(1, "processes-request-works-");
    requestFolderService.setInsertExecutor(executor);
    return executor;
  }

  private static ThreadPoolTaskExecutor newExecutor(int threads, String threadNamePrefix) {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(threads);
    executor.setMaxPoolSize(threads);
    executor.setQueueCapacity(QUEUE_CAPACITY);
    executor.setThreadNamePrefix(threadNamePrefix);
    executor.initialize();
    return executor;
  }

}
