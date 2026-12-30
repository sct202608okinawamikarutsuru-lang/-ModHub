package com.modhub.controller;

import com.modhub.service.ModArchiveService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.io.IOException;

@Controller
@PreAuthorize("hasRole('ADMIN')")
public class ModArchiveController {
    private final ModArchiveService archive;
    public ModArchiveController(ModArchiveService archive) { this.archive = archive; }

    @GetMapping("/admin/archive")
    public String archive(@RequestParam(defaultValue = "0") int page, Model model) {
        model.addAttribute("mods", archive.findArchived(page));
        return "mod-archive";
    }

    @PostMapping("/admin/archive/{id}/withdraw")
    public String withdraw(@PathVariable Long id, RedirectAttributes redirect) {
        try {
            archive.withdraw(id);
            redirect.addFlashAttribute("message", "MODを非公開にしました。DBと実ファイルは保管しています。");
        } catch (IllegalArgumentException ex) { redirect.addFlashAttribute("error", ex.getMessage()); }
        return "redirect:/admin/archive";
    }

    @PostMapping("/admin/archive/{id}/restore")
    public String restore(@PathVariable Long id, RedirectAttributes redirect) {
        try {
            archive.restore(id);
            redirect.addFlashAttribute("message", "MODを再公開しました。");
        } catch (IOException ex) {
            redirect.addFlashAttribute("error", "実ファイルが欠損しているか、検査ができないため再公開できません。");
        } catch (IllegalArgumentException ex) {
            redirect.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/archive";
    }
}
