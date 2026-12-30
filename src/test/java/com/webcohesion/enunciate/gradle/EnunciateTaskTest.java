/*
 * Copyright 2015 Web Cohesion
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package com.webcohesion.enunciate.gradle;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Runs the enunciate task in a small project.
 */
public class EnunciateTaskTest {

	@Rule
	public TemporaryFolder projectDir = new TemporaryFolder();

	@Test
	public void runsFromConfigurationCache() throws IOException {
		write("settings.gradle", "");
		write("build.gradle", "plugins { id 'com.webcohesion.enunciate' }");
		write("src/main/enunciate/enunciate.xml", "<enunciate/>");
		write("src/main/java/First.java", "public class First {}");

		BuildResult result = runEnunciate();
		assertTrue(result.getOutput().contains("Configuration cache entry stored"));

		// The new source file makes the task run again, now with its fields restored from the cache.
		write("src/main/java/Second.java", "public class Second {}");

		result = runEnunciate();
		assertTrue(result.getOutput().contains("Reusing configuration cache"));
		assertEquals(TaskOutcome.SUCCESS, result.task(":enunciate").getOutcome());
	}

	private BuildResult runEnunciate() {
		return GradleRunner.create()
				.withProjectDir(projectDir.getRoot())
				.withPluginClasspath()
				.withArguments("enunciate", "--configuration-cache")
				.build();
	}

	private void write(String file, String content) throws IOException {
		Path path = projectDir.getRoot().toPath().resolve(file);
		Files.createDirectories(path.getParent());
		Files.writeString(path, content);
	}
}
