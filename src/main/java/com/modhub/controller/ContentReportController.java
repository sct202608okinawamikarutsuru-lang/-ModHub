package com.modhub.controller;

import com.modhub.service.ContentReportService;
import com.modhub.service.ModService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class ContentReportController {
    private final ContentReportService reports;
    private final ModService mods;
    public ContentReportController(ContentReportService reports, ModService mods) {
        this.reports = reports; this.mods = mods;
    }

    @GetMapping("/guidelines")
    public String guidelines() { return "guidelines"; }

    @GetMapping("/mods/{id}/report")
    public String form(@PathVariable Long id, Model model) {
        model.addAttribute("modItem", mods.findById(id).orElseThrow(() -> new IllegalArgumentException("指定されたMODが見つかりません。")));
        return "report-form";
    }

    @PostMapping("/mods/{id}/report")
    public String submit(@PathVariable Long id, @RequestParam String category, @RequestParam String details,
                         @RequestParam(defaultValue = "") String contact, RedirectAttributes redirect) {
        try {
            reports.submit(id, category, details, contact);
            redirect.addFlashAttribute("message", "通報を受け付けました。管理者が確認します。");
            return "redirect:/mods/" + id;
        } catch (IllegalArgumentException | IllegalStateException ex) {
            redirect.addFlashAttribute("error", ex.getMessage());
            return "redirect:/mods/" + id + "/report";
        }
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/admin/reports")
    public String list(@RequestParam(defaultValue = "false") boolean handled,
                       @RequestParam(defaultValue = "0") int page, Model model) {
        model.addAttribute("reports", reports.list(handled, page));
        model.addAttribute("handled", handled);
        return "reports";
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/admin/reports/{id}/handle")
    public String handle(@PathVariable Long id, @RequestParam(defaultValue = "false") boolean removeMod,
                         RedirectAttributes redirect) {
        try {
            reports.handle(id, removeMod);
            redirect.addFlashAttribute("message", "通報の対応を記録しました。");
        } catch (IllegalArgumentException ex) {
            redirect.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/reports";
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/admin/reports/{id}/delete")
    public String delete(@PathVariable Long id, RedirectAttributes redirect) {
        try { reports.deleteHandled(id); }
        catch (IllegalArgumentException ex) { redirect.addFlashAttribute("error", ex.getMessage()); }
        return "redirect:/admin/reports?handled=true";
    }
}
