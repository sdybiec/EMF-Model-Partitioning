// SPDX-License-Identifier: EPL-2.0

package com.example.tracker.edit;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.eclipse.emf.common.command.BasicCommandStack;
import org.eclipse.emf.common.command.Command;
import org.eclipse.emf.common.command.CommandStack;
import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.Diagnostician;
import org.eclipse.emf.edit.command.CommandParameter;
import org.eclipse.emf.edit.command.CopyToClipboardCommand;
import org.eclipse.emf.edit.command.CreateChildCommand;
import org.eclipse.emf.edit.command.DeleteCommand;
import org.eclipse.emf.edit.command.PasteFromClipboardCommand;
import org.eclipse.emf.edit.command.SetCommand;
import org.eclipse.emf.edit.provider.IItemLabelProvider;
import org.eclipse.emf.edit.provider.IItemPropertyDescriptor;
import org.eclipse.emf.edit.provider.IItemPropertySource;
import org.eclipse.emf.edit.provider.ITreeItemContentProvider;

import com.example.tracker.Portfolio;
import com.example.tracker.Project;
import com.example.tracker.Task;
import com.example.tracker.TrackerPackage;
import com.humanfactor.emf.partitioning.core.StoreInspection;

/**
 * What a user does in the editor EMF generates for the tracker, as the calls it makes into EMF.Edit: expand the tree,
 * select a task and keep it selected while browsing elsewhere, read and set its properties, create a child, undo and
 * redo, delete a task another depends on, copy and paste, validate, and save. Each step records what the user would
 * see, as text, so that one cell's run can be compared step by step with the run on a model in one resource.
 *
 * <p>Two ways to save: as the generated editor's {@code doSave} does, each resource in the resource set saved on its
 * own, and as Tessera asks, {@code manager.save()}. After the save, the model is opened afresh in the same cell and
 * written out, so what was stored is compared too.
 */
final class EditorScript {

    /** How the script saves. */
    enum Save {
        /** As the generated editor's {@code doSave}: {@code save} on every resource with contents. */
        EDITOR,
        /** {@code manager.save()} under Tessera; for one resource, its {@code save}. */
        TESSERA
    }

    private EditorScript() {
    }

    /** Runs the script in a session of {@code cell} over the model in {@code dir}; each step's view, in order. */
    static Map<String, String> run(EditorSession.Cell cell, Path dir, Save save) {
        EditorSession s = EditorSession.open(cell, dir);
        Map<String, String> views = new LinkedHashMap<>();
        CommandStack stack = s.domain.getCommandStack();

        step(views, "1 expand the tree", () -> tree(s, s.root, ""));

        Task[] selected = new Task[1];
        step(views, "2 select P0-T0", () -> {
            selected[0] = s.root.getProjects().get(0).getTasks().get(0);
            return properties(s, selected[0]);
        });
        step(views, "3 browse projects 1 to 3", () -> s.root.getProjects().subList(1, EditorSession.PROJECTS).stream()
                .flatMap(p -> p.getTasks().stream()).map(t -> label(s, t)).collect(Collectors.joining(", ")));
        step(views, "4 the selection's properties, after browsing", () -> properties(s, selected[0]));
        step(views, "5 set the selection's title", () -> {
            Command set = SetCommand.create(s.domain, selected[0], TrackerPackage.Literals.TASK__TITLE, "P0-T0 edited");
            boolean executable = set.canExecute();
            stack.execute(set);
            return "executable " + executable + "; can undo " + stack.canUndo() + "; model reads "
                    + s.root.getProjects().get(0).getTasks().get(0).getTitle();
        });

        step(views, "5b the same write, without the command stack", () -> {
            Task task = selected[0];
            String before = task.getTitle();
            task.setTitle(before); // the same value: changes nothing, wherever it goes
            task.setTitle(before + " direct");
            String now = task.getTitle();
            task.setTitle(before);
            return "wrote, the object read " + now;
        });
        step(views, "6 create a task in project 1", () -> {
            Project project = s.root.getProjects().get(1);
            CommandParameter child = s.domain.getNewChildDescriptors(project, null).stream()
                    .map(CommandParameter.class::cast)
                    .filter(c -> c.getEStructuralFeature() == TrackerPackage.Literals.PROJECT__TASKS)
                    .findFirst().orElseThrow();
            Command create = CreateChildCommand.create(s.domain, project, child, List.of(project));
            stack.execute(create);
            Task added = (Task) create.getResult().iterator().next();
            stack.execute(SetCommand.create(s.domain, added, TrackerPackage.Literals.TASK__TITLE, "P1-new"));
            return titles(s.root.getProjects().get(1));
        });
        step(views, "7 undo twice", () -> {
            stack.undo();
            stack.undo();
            return titles(s.root.getProjects().get(1)) + "; can redo " + stack.canRedo();
        });
        step(views, "8 redo twice", () -> {
            stack.redo();
            stack.redo();
            return titles(s.root.getProjects().get(1)) + "; can undo " + stack.canUndo();
        });

        step(views, "9 delete P0-T1, which P1-T0 depends on", () -> {
            Task doomed = s.root.getProjects().get(0).getTasks().get(1);
            stack.execute(DeleteCommand.create(s.domain, doomed));
            return "P1-T0 depends on " + dependsOn(s.root.getProjects().get(1).getTasks().get(0));
        });
        step(views, "10 copy P3-T1 and paste it into project 2", () -> {
            stack.execute(CopyToClipboardCommand.create(s.domain, s.root.getProjects().get(3).getTasks().get(1)));
            Project target = s.root.getProjects().get(2);
            stack.execute(PasteFromClipboardCommand.create(s.domain, target, TrackerPackage.Literals.PROJECT__TASKS));
            Task pasted = target.getTasks().get(target.getTasks().size() - 1);
            return titles(target) + "; the copy depends on " + dependsOn(pasted);
        });
        step(views, "10b create project 4, with a task", () -> {
            CommandParameter child = s.domain.getNewChildDescriptors(s.root, null).stream()
                    .map(CommandParameter.class::cast)
                    .filter(c -> c.getEStructuralFeature() == TrackerPackage.Literals.PORTFOLIO__PROJECTS)
                    .findFirst().orElseThrow();
            Command create = CreateChildCommand.create(s.domain, s.root, child, List.of(s.root));
            stack.execute(create);
            Project added = (Project) create.getResult().iterator().next();
            stack.execute(SetCommand.create(s.domain, added, TrackerPackage.Literals.PROJECT__NAME, "Project 4"));
            CommandParameter task = s.domain.getNewChildDescriptors(added, null).stream()
                    .map(CommandParameter.class::cast).findFirst().orElseThrow();
            Command createTask = CreateChildCommand.create(s.domain, added, task, List.of(added));
            stack.execute(createTask);
            stack.execute(SetCommand.create(s.domain, createTask.getResult().iterator().next(),
                    TrackerPackage.Literals.TASK__TITLE, "P4-T0"));
            return s.root.getProjects().size() + " projects; " + titles(added);
        });
        step(views, "11 validate", () -> {
            Diagnostic diagnostic = Diagnostician.INSTANCE.validate(s.root);
            return severity(diagnostic) + ", " + diagnostic.getChildren().size() + " problems"
                    + diagnostic.getChildren().stream().map(d -> "; " + d.getMessage()).collect(Collectors.joining());
        });
        step(views, "12 dirty before saving", () -> "save needed " + ((BasicCommandStack) stack).isSaveNeeded());
        step(views, "13 save (" + save + ")", () -> save(s, save));
        step(views, "14 reopen and read everything", () -> everything(EditorSession.open(cell, dir).root));
        step(views, "15 what an inspection of the store finds", () -> cell.partitioned()
                ? StoreInspection.inspect(dir).findings().toString().replaceAll("file:/[^ ]*", "<file>")
                : "[]");
        return views;
    }

    private static String save(EditorSession s, Save save) throws IOException {
        if (save == Save.TESSERA && s.manager != null) {
            s.manager.save();
            return "saved";
        }
        // The generated editor's doSave: every resource with contents, saved on its own if it changed. Under Tessera
        // that is one resource a partition; the count is not compared.
        Map<Object, Object> options = new HashMap<>();
        options.put(Resource.OPTION_SAVE_ONLY_IF_CHANGED, Resource.OPTION_SAVE_ONLY_IF_CHANGED_MEMORY_BUFFER);
        int saved = 0;
        for (Resource resource : new ArrayList<>(s.resourceSet.getResources())) {
            if (resource.isLoaded() && !resource.getContents().isEmpty()
                    && !s.domain.isReadOnly(resource)) {
                resource.save(options);
                saved++;
            }
        }
        return saved > 0 ? "saved" : "saved nothing";
    }

    // ---- what the user sees ---------------------------------------------------------------------------------------

    private static String tree(EditorSession s, Object node, String indent) {
        StringBuilder out = new StringBuilder(indent).append(label(s, node)).append('\n');
        ITreeItemContentProvider content = (ITreeItemContentProvider) s.adapterFactory.adapt(node,
                ITreeItemContentProvider.class);
        if (content != null) {
            for (Object child : content.getChildren(node)) {
                out.append(tree(s, child, indent + "  "));
            }
        }
        return out.toString();
    }

    private static String label(EditorSession s, Object object) {
        IItemLabelProvider labels = (IItemLabelProvider) s.adapterFactory.adapt(object, IItemLabelProvider.class);
        return labels == null ? String.valueOf(object) : labels.getText(object);
    }

    private static String properties(EditorSession s, EObject object) {
        IItemPropertySource source = (IItemPropertySource) s.adapterFactory.adapt(object, IItemPropertySource.class);
        List<String> shown = new ArrayList<>();
        shown.add("proxy " + object.eIsProxy());
        for (IItemPropertyDescriptor descriptor : source.getPropertyDescriptors(object)) {
            Object value = descriptor.getPropertyValue(object);
            shown.add(descriptor.getDisplayName(object) + "=" + descriptor.getLabelProvider(object).getText(value));
        }
        return String.join(", ", shown);
    }

    private static String titles(Project project) {
        return project.getTasks().stream().map(Task::getTitle).collect(Collectors.joining(", ", "[", "]"));
    }

    private static String dependsOn(Task task) {
        return task.getDependsOn().stream()
                .map(t -> t.eIsProxy() ? "a proxy that does not resolve" : t.getTitle())
                .collect(Collectors.joining(", ", "[", "]"));
    }

    private static String everything(Portfolio root) {
        StringBuilder out = new StringBuilder(root.getName()).append('\n');
        for (Project project : root.getProjects()) {
            out.append("  ").append(project.getName()).append('\n');
            for (Task task : project.getTasks()) {
                out.append("    ").append(task.getTitle()).append(task.isDone() ? " (done)" : "")
                        .append(" depends on ").append(dependsOn(task)).append('\n');
            }
        }
        return out.toString();
    }

    private static String severity(Diagnostic diagnostic) {
        return switch (diagnostic.getSeverity()) {
            case Diagnostic.OK -> "OK";
            case Diagnostic.INFO -> "INFO";
            case Diagnostic.WARNING -> "WARNING";
            case Diagnostic.ERROR -> "ERROR";
            default -> "CANCEL";
        };
    }

    // ---- steps -------------------------------------------------------------------------------------------------------

    @FunctionalInterface
    private interface View {
        String get() throws Exception;
    }

    private static void step(Map<String, String> views, String name, View view) {
        String seen;
        try {
            seen = view.get();
        } catch (Exception | Error e) {
            if (e instanceof Error error && !(error instanceof AssertionError)) {
                throw error;
            }
            String message = e.getMessage() == null ? "" : e.getMessage().lines().findFirst().orElse("");
            seen = "threw " + e.getClass().getSimpleName() + ": " + message.replaceAll("file:/[^ ]*", "<file>");
        }
        views.put(name, seen);
    }
}
