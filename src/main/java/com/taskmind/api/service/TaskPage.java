package com.taskmind.api.service;

import java.util.List;

/**
 * Uma página da listagem.
 *
 * @param tasks tarefas da página, na ordem de cadastro
 * @param total quantas tarefas passam no filtro, somando todas as páginas
 */
public record TaskPage(List<TaskView> tasks, long total) {

    public TaskPage {
        tasks = List.copyOf(tasks);
    }
}
