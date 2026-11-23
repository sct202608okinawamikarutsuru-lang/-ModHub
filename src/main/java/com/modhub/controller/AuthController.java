package com.modhub.controller;

import com.modhub.dto.RegisterForm;
import com.modhub.model.User;
import com.modhub.repository.UserRepository;
import jakarta.validation.Valid;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

@Controller
public class AuthController {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public AuthController(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    @GetMapping("/register")
    public String registerForm(Model model) {
        model.addAttribute("registerForm", new RegisterForm());
        return "register";
    }

    @PostMapping("/register")
    public String register(@Valid @ModelAttribute("registerForm") RegisterForm form,
                           BindingResult bindingResult, Model model) {
        if (!form.getPassword().equals(form.getPasswordConfirm())) {
            bindingResult.rejectValue("passwordConfirm", "mismatch", "パスワードが一致しません。");
        }
        if (userRepository.existsByUsername(form.getUsername())) {
            bindingResult.rejectValue("username", "duplicate", "そのユーザー名は既に使われています。");
        }
        if (bindingResult.hasErrors()) {
            return "register";
        }
        User user = new User(form.getUsername(),
                passwordEncoder.encode(form.getPassword()), "ROLE_USER");
        userRepository.save(user);
        return "redirect:/login?registered";
    }
}
