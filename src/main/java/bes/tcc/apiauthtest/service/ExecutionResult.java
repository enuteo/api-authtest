package bes.tcc.apiauthtest.service;

import java.nio.file.Path;
import java.util.Optional;

public record ExecutionResult(Path reportPath, Optional<Path> failureReportPath, boolean failed) {
}
