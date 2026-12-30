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

import java.io.File;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.stream.Collectors;

import org.gradle.api.DefaultTask;
import org.gradle.api.JavaVersion;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.ConfigurationContainer;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileTree;
import org.gradle.api.file.ProjectLayout;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.logging.Logger;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputDirectories;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.TaskCollection;
import org.gradle.api.tasks.compile.CompileOptions;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.api.tasks.util.PatternFilterable;
import org.gradle.api.tasks.util.PatternSet;
import org.gradle.work.DisableCachingByDefault;

import com.webcohesion.enunciate.Enunciate;
import com.webcohesion.enunciate.module.EnunciateModule;

/**
 * Enunciate task.
 * 
 * Provides Gradle DSL for configuration of the Enunciate API.
 * Only Java / Docs output tested at this time.
 * 
 * @author Jesper Skov
 */
@DisableCachingByDefault(because = "Enunciate also reads the compile classpath, which is not declared as a task input")
public class EnunciateTask extends DefaultTask {
	// Copied from Enunciate Maven plugin
	private static final List<String> VALID_CLASSPATH_TYPES = Arrays.asList("jar", "bundle", "eclipse-plugin", "ejb", "ejb-client");

	private final Logger log;
	private final Property<String> buildDirectoryName;
	private final DirectoryProperty buildDirectory;
	private final Property<String> configurationFileName;
	private final RegularFileProperty configurationFile;
	private final Property<String> classpathConfigName;
	private final FileCollection classpath;
	private final Provider<JavaVersion> sourceCompatibility;
	private final Provider<JavaVersion> targetCompatibility;
	private final Provider<String> compilerEncoding;
	private final FileCollection bootstrapClasspath;
	private final ListProperty<String> extraJavacArgs;
	private final MapProperty<String, File> exports;
	private final PatternFilterable filter = new PatternSet();
	private final ConfigurableFileCollection sourcePath;
	private final Property<FileTree> matchingSourceFiles;
	private final ConfigurableFileCollection enunciateModules;

	public EnunciateTask() {
		ObjectFactory of = getProject().getObjects();
		ProjectLayout layout = getProject().getLayout();

		log = getLogger();

		buildDirectoryName = of.property(String.class)
				.convention("enunciate");
		buildDirectory = of.directoryProperty()
				.convention(layout.getBuildDirectory().dir(buildDirectoryName));
		configurationFileName = of.property(String.class)
				.convention("src/main/enunciate/enunciate.xml");
		configurationFile = of.fileProperty()
				.convention(layout.getProjectDirectory().file(configurationFileName));
		
		classpathConfigName = of.property(String.class)
				.convention("compileClasspath");

		extraJavacArgs = of.listProperty(String.class);
		exports = of.mapProperty(String.class, File.class);
		
		dependsOn(getProject().getTasks().getByName("classes"));

		sourcePath = getProject().files();
		enunciateModules = getProject().files();

		// With the configuration cache, Gradle saves the fields of this task and later runs it without the project.
		// It cannot save configurations, source sets or other tasks, so they are only local variables here and the
		// fields hold providers and file collections. For the same reason run() must not use getProject().
		JavaPluginExtension javaPluginExtension = getProject().getExtensions().findByType(JavaPluginExtension.class);
		SourceSet mainSourceSet = javaPluginExtension.getSourceSets().findByName("main");
		ConfigurationContainer configurations = getProject().getConfigurations();
		TaskCollection<JavaCompile> javaCompilers = getProject().getTasks().withType(JavaCompile.class);

		matchingSourceFiles = of.property(FileTree.class)
			.convention(getProject().provider(() -> mainSourceSet.getAllJava().getAsFileTree().matching(filter)));
		classpath = getProject().files(classpathConfigName.map(configurations::getByName));
		sourceCompatibility = getProject().provider(javaPluginExtension::getSourceCompatibility);
		targetCompatibility = getProject().provider(javaPluginExtension::getTargetCompatibility);

		Provider<CompileOptions> firstCompilerOptions = getProject().provider(() ->
			javaCompilers.isEmpty() ? null : javaCompilers.iterator().next().getOptions());
		compilerEncoding = firstCompilerOptions.map(CompileOptions::getEncoding);
		bootstrapClasspath = getProject().files(firstCompilerOptions.map(CompileOptions::getBootstrapClasspath)
			.orElse(getProject().files()));
	}

	public void setEnunciateModuleConfig(Configuration configuration) {
		enunciateModules.setFrom(configuration);
	}

	public void setClasspathConfigName(Provider<String> configNameProvider) {
		classpathConfigName.set(configNameProvider);
	}
	
	public void setClasspathConfigName(String configName) {
		classpathConfigName.set(configName);
	}
	
	@Input
	public Property<String> getClasspathConfigName() {
		return classpathConfigName;
	}

	@InputFiles
	@PathSensitive(PathSensitivity.RELATIVE)
	public Property<FileTree> getMatchingSourceFiles() {
		return matchingSourceFiles;
	}
	
	public void exclude(String pattern) {
		filter.exclude(pattern);
	}
	
	public void include(String pattern) {
		filter.include(pattern);
	}
	
	@OutputDirectories
	public MapProperty<String, File> getExports() {
		return exports;
	}
	
	public void export(String id, File destination) {
		exports.put(id, destination);
	}

	public void sourcepath(Object... sourcePaths) {
		sourcePath.from(sourcePaths);
	}

	@OutputDirectory
	public DirectoryProperty getBuildDir() {
		return buildDirectory;
	}

	@InputFile
	@PathSensitive(PathSensitivity.NONE)
	public RegularFileProperty getConfigurationFile() {
		return configurationFile;
	}

	@Input
	public ListProperty<String> getExtraJavacArgs() {
		return extraJavacArgs;
	}

	public void setExtraJavacArgs(List<String> extraJavacArgs) {
		this.extraJavacArgs.set(extraJavacArgs);
	}

	@Input
	public Property<String> getBuildDirectoryName() {
		return buildDirectoryName;
	}

	public void setBuildDirName(String buildDirName) {
		buildDirectoryName.set(buildDirName);
	}

	@Input
	public Property<String> getConfigurationFileName() {
		return configurationFileName;
	}

	public void setConfigFileName(String configFileName) {
		configurationFileName.set(configFileName);
	}

	@TaskAction
	public void run() {
		File configFile = configurationFile.get().getAsFile();
		if (!configFile.exists()) {
			log.info("Enunciate task did nothing - did not find configuration file {}", configFile);
		}
		
		List<URL> moduleUrls = enunciateModules.getFiles().stream()
			.map(this::fileToUrl)
			.collect(Collectors.toList());
		URL[] moduleUrlsArray = moduleUrls.toArray(new URL[moduleUrls.size()]);
		
		ClassLoader contextClassLoader = Thread.currentThread().getContextClassLoader();
		try (URLClassLoader moduleClassloader = new URLClassLoader(moduleUrlsArray, contextClassLoader)) {
			Thread.currentThread().setContextClassLoader(moduleClassloader);

			printFoundEnunciateModules();
			configureAndInvokeEnunciate();
		} catch (Exception e) {
			throw new IllegalStateException("Failed to invoke Enunciate", e);
		} finally {
			Thread.currentThread().setContextClassLoader(contextClassLoader);
		}
	}

	private void printFoundEnunciateModules() {
		ServiceLoader<EnunciateModule> moduleLoader = ServiceLoader.load(EnunciateModule.class);
		log.info("Modules:");
		moduleLoader.forEach(em -> log.info(" {}", em));
	}

	private void configureAndInvokeEnunciate() {
		Set<File> inputFiles = matchingSourceFiles.get().getFiles();
		
		Enunciate enunciate = new Enunciate();
		enunciate.setLogger(new EnunciateLoggerBridge(log));
		enunciate.setBuildDir(buildDirectory.get().getAsFile());
		enunciate.setSourceFiles(inputFiles);
		enunciate.setClasspath(getClasspathJars());
		enunciate.getCompilerArgs().addAll(buildCompilerArgs());
		enunciate.getCompilerArgs().addAll(extraJavacArgs.get());
		
		ArrayList<File> sourcePathArg = new ArrayList<>(sourcePath.getFiles());
		log.info("Adding sourcepath {}", sourcePathArg);
		enunciate.setSourcepath(sourcePathArg);
		
		File configFile = configurationFile.get().getAsFile();
		log.info("Using config {}", configFile);
		enunciate.loadConfiguration(configFile);
		enunciate.getConfiguration().setBase(configFile.getParentFile());
		
		enunciate.loadDiscoveredModules();

		for (Map.Entry<String, File> export : exports.get().entrySet()) {
			log.info("Adding export {} : {}", export.getKey(), export.getValue());
			enunciate.addExport(export.getKey(), export.getValue());
		}
		
		// Only one task at a time: Enunciate's Swagger module keeps the operationIds in a static map that is not
		// thread-safe, and Gradle can run these tasks in parallel (with the configuration cache or --parallel).
		synchronized (Enunciate.class) {
			enunciate.run();
		}
	}

	private URL fileToUrl(File f) {
		try {
			return f.toURI().toURL();
		} catch (MalformedURLException e) {
			throw new IllegalStateException("Bad file->URL conversion for " + f, e);
		}
	}

	// Filters out files that are invalid in classpath context.
	// An example is .pom files which may appear when BOMs are used.
	private List<File> getClasspathJars() {
		return classpath.getFiles()
				.stream()
				.filter(this::isValidClasspathElement)
				.collect(Collectors.toList());
	}
	
	private boolean isValidClasspathElement(File f) {
		String type = f.getName().replaceFirst(".*[.]", "").toLowerCase();
		boolean include = f.isDirectory() || VALID_CLASSPATH_TYPES.contains(type);
		log.debug("Include {} , type '{}' : {}", f.getName(), type, include);
		return include;
	}

	private List<String> buildCompilerArgs() {
        List<String> args = new ArrayList<>(Arrays.asList(
                "-source", sourceCompatibility.get().toString(),
                "-target", targetCompatibility.get().toString(),
                "-encoding", compilerEncoding.getOrElse(Charset.defaultCharset().name())));

		if (!bootstrapClasspath.isEmpty()) {
			args.add("-bootclasspath");
			args.add(bootstrapClasspath.getAsPath());
		}
		
		return args;
	}
}
