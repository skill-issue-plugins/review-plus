package io.github.shegare.reviewplus;

import com.intellij.collaboration.util.RefComparisonChange;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vcs.FilePath;

final class FileReviewPath {
    private FileReviewPath() {
    }

    static FilePath changedFile(RefComparisonChange change) {
        return change.getFilePathAfter() != null ? change.getFilePathAfter() : change.getFilePathBefore();
    }

    static String relativePath(RefComparisonChange change, String root) {
        FilePath file = changedFile(change);
        if (file == null || !FileUtil.isAncestor(root, file.getPath(), true)) {
            return null;
        }
        return FileUtil.getRelativePath(root, file.getPath(), '/');
    }
}
