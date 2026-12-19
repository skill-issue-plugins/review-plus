package io.github.shegare.reviewplus;

import com.intellij.collaboration.ui.codereview.changes.CodeReviewChangeListDataKeys;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.JBUI;
import org.jetbrains.plugins.github.authentication.accounts.GithubAccount;
import org.jetbrains.plugins.github.pullrequest.action.GHPRActionKeys;
import org.jetbrains.plugins.github.pullrequest.data.provider.GHPRReviewDataProvider;
import org.jetbrains.plugins.github.pullrequest.ui.details.model.GHPRChangeListViewModel;
import org.jetbrains.plugins.github.pullrequest.ui.details.model.GHPRCumulativeChangeListViewModel;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.io.IOException;

public final class CommentOnFileAction extends DumbAwareAction {
    @Override
    public ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void update(AnActionEvent event) {
        event.getPresentation().setEnabledAndVisible(findTarget(event) != null);
    }

    @Override
    public void actionPerformed(AnActionEvent event) {
        Project project = event.getProject();
        CommentTarget target = findTarget(event);
        if (project != null && target != null) {
            new CommentDialog(project, target).show();
        }
    }

    private static CommentTarget findTarget(AnActionEvent event) {
        if (event.getProject() == null || !(event.getData(GHPRChangeListViewModel.Companion.getDATA_KEY())
                instanceof GHPRCumulativeChangeListViewModel)) {
            return null;
        }

        var changes = event.getData(CodeReviewChangeListDataKeys.INSTANCE.getSELECTED_CHANGES());
        var pullRequestId = event.getData(GHPRActionKeys.getPULL_REQUEST_ID());
        var connectedProject = event.getData(GHPRActionKeys.getPULL_REQUESTS_CONNECTED_PROJECT_VM());
        if (changes == null || changes.size() != 1 || pullRequestId == null || connectedProject == null) {
            return null;
        }

        var dataContext = connectedProject.getDataContext();
        var provider = dataContext.getDataProviderRepository$intellij_vcs_github().findDataProvider(pullRequestId);
        if (provider == null || !provider.getReviewData().canComment()) {
            return null;
        }
        var repositoryService = dataContext.getRepositoryDataService();
        var root = repositoryService.getRepositoryMapping().getGitRepository().getRoot();
        String path = FileReviewPath.relativePath(changes.getFirst(), root.getPath());
        return path == null ? null : new CommentTarget(dataContext.getSecurityService().getAccount(),
                path, provider.getReviewData());
    }

    private record CommentTarget(GithubAccount account, String path, GHPRReviewDataProvider review) {
        void addToReview(ProgressIndicator indicator, String body) throws IOException {
            new DraftFileReview(account, review).addComment(indicator, path, body);
        }
    }

    private static final class CommentDialog extends DialogWrapper {
        private final Project project;
        private final CommentTarget target;
        private final JBTextArea comment = new JBTextArea(7, 52);

        private CommentDialog(Project project, CommentTarget target) {
            super(project);
            this.project = project;
            this.target = target;
            setTitle("Comment on File");
            setOKButtonText("Add to Review");
            comment.setLineWrap(true);
            comment.setWrapStyleWord(true);
            init();
        }

        @Override
        protected JComponent createCenterPanel() {
            JBLabel file = new JBLabel();
            file.putClientProperty("html.disable", true);
            file.setText(target.path());
            file.setLabelFor(comment);
            JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
            panel.add(file, BorderLayout.NORTH);
            panel.add(new JBScrollPane(comment), BorderLayout.CENTER);
            return panel;
        }

        @Override
        public JComponent getPreferredFocusedComponent() {
            return comment;
        }

        @Override
        protected ValidationInfo doValidate() {
            return comment.getText().isBlank() ? new ValidationInfo("Enter a comment.", comment) : null;
        }

        @Override
        protected void doOKAction() {
            String body = comment.getText();
            try {
                ProgressManager.getInstance().run(new Task.WithResult<Void, IOException>(
                        project, getContentPanel(), "Adding Comment to GitHub Review", false) {
                    @Override
                    protected Void compute(ProgressIndicator indicator) throws IOException {
                        target.addToReview(indicator, body);
                        return null;
                    }
                });
            } catch (IOException exception) {
                setErrorText("GitHub could not confirm the draft comment. Check your review before retrying. "
                        + exception.getLocalizedMessage());
                return;
            }
            super.doOKAction();
        }
    }
}
