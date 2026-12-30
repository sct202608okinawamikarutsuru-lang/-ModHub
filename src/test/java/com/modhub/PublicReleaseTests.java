package com.modhub;

import com.modhub.dto.ModForm;
import com.modhub.model.*;
import com.modhub.repository.*;
import com.modhub.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class PublicReleaseTests {
    @Autowired MockMvc mvc;
    @Autowired ModRepository mods;
    @Autowired UserRepository users;
    @Autowired DeletionRequestRepository deletionRequests;
    @Autowired ContentReportRepository reports;
    @Autowired FileStorageService storage;
    @Autowired ModService modService;
    @Autowired PasswordEncoder encoder;

    private static byte[] jar() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            zip.write("Manifest-Version: 1.0\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return out.toByteArray();
    }

    @Test
    void approvalIsLogicalDeletionAndOnlyAdminCanRestore() throws Exception {
        User owner = users.save(new User("owner-" + UUID.randomUUID(), encoder.encode("Test-user-password"), "ROLE_USER"));
        Mod mod = new Mod();
        mod.setUser(owner);
        mod.setTitle("release-archive-test");
        mod.setFileName("test.jar");
        mod.setStoredFileName(UUID.randomUUID() + ".jar");
        mod.setThumbnailName(UUID.randomUUID() + ".png");
        byte[] jar = jar();
        mod.setFileHash(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(jar)));
        mod.setFileSize(jar.length);
        var jarPath = storage.productionPath(mod.getStoredFileName(), false);
        var thumbPath = storage.productionPath(mod.getThumbnailName(), true);
        Files.write(jarPath, jar);
        ImageIO.write(new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB), "png", thumbPath.toFile());
        mod = mods.saveAndFlush(mod);
        Long id = mod.getId();
        DeletionRequest deletion = deletionRequests.saveAndFlush(new DeletionRequest(mod, owner, "テスト"));
        try {
            mvc.perform(get("/mods/" + id)).andExpect(status().isOk());
            mvc.perform(get("/mods/" + id + "/download")).andExpect(status().isOk());
            mvc.perform(get("/thumbnails/" + mod.getThumbnailName())).andExpect(status().isOk());
            ModForm form = new ModForm();
            form.setTitle("not admitted");
            assertThrows(IllegalArgumentException.class, () -> modService.updateMod(id, form,
                    new MockMultipartFile("jarFile", "test.jar", "application/java-archive", jar), null, owner));

            mvc.perform(post("/admin/deletion-requests/" + deletion.getId() + "/approve").with(user(owner.getUsername()).roles("USER")).with(csrf()))
                    .andExpect(status().isForbidden());
            mvc.perform(post("/admin/deletion-requests/" + deletion.getId() + "/approve").with(user("admin").roles("ADMIN")).with(csrf()))
                    .andExpect(status().is3xxRedirection());
            assertTrue(mods.findById(id).orElseThrow().isWithdrawn());
            assertEquals(DeletionStatus.APPROVED, deletionRequests.findById(deletion.getId()).orElseThrow().getStatus());
            assertTrue(Files.exists(jarPath));
            assertTrue(Files.exists(thumbPath));
            mvc.perform(get("/mods/" + id)).andExpect(status().isNotFound());
            mvc.perform(get("/mods/" + id + "/download")).andExpect(status().isNotFound());
            mvc.perform(get("/thumbnails/" + mod.getThumbnailName())).andExpect(status().isNotFound());
            assertTrue(modService.findMods("release-archive-test", null, null,
                    org.springframework.data.domain.PageRequest.of(0, 20)).isEmpty());
            mvc.perform(get("/admin/archive").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
            mvc.perform(post("/admin/archive/" + id + "/restore").with(user("admin").roles("ADMIN")).with(csrf()))
                    .andExpect(status().is3xxRedirection());
            assertFalse(mods.findById(id).orElseThrow().isWithdrawn());
            mvc.perform(get("/mods/" + id + "/download")).andExpect(status().isOk());

            // 通報は匿名で受付可能、内容は管理者だけが確認できる。通報対応も論理削除。
            mvc.perform(get("/mods/" + id + "/report")).andExpect(status().isOk());
            mvc.perform(post("/mods/" + id + "/report").with(csrf()).param("category", "著作権・再配布")
                    .param("details", "確認用の通報")).andExpect(status().is3xxRedirection());
            ContentReport report = reports.findAll().stream().filter(r -> id.equals(r.getModId())).findFirst().orElseThrow();
            mvc.perform(get("/admin/reports").with(user(owner.getUsername()).roles("USER"))).andExpect(status().isForbidden());
            mvc.perform(get("/admin/reports").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
            mvc.perform(post("/admin/reports/" + report.getId() + "/handle").with(user("admin").roles("ADMIN")).with(csrf())
                    .param("removeMod", "true")).andExpect(status().is3xxRedirection());
            assertTrue(mods.findById(id).orElseThrow().isWithdrawn());
            assertTrue(reports.findById(report.getId()).orElseThrow().isHandled());
            assertTrue(Files.exists(jarPath));
        } finally {
            // テスト専用DBだけを片付ける。
            reports.findAll().stream().filter(r -> id.equals(r.getModId())).forEach(reports::delete);
            deletionRequests.deleteById(deletion.getId());
            mods.deleteById(id);
            users.deleteById(owner.getId());
            Files.deleteIfExists(jarPath);
            Files.deleteIfExists(thumbPath);
        }
    }

    @Test
    void anonymousPagesAndRegistrationValidation() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(header().exists("Content-Security-Policy"));
        mvc.perform(get("/guidelines")).andExpect(status().isOk());
        mvc.perform(post("/register").with(csrf()).param("username", "admin").param("password", "short"))
                .andExpect(status().isOk()).andExpect(view().name("register"));
        mvc.perform(post("/register").param("username", "csrf-test")).andExpect(status().isForbidden());
    }
}
