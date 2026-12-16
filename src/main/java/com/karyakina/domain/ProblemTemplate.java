package com.karyakina.domain;
import jakarta.persistence.*;
@Entity
public class ProblemTemplate {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 100) private String title;
    @Column(nullable = false, columnDefinition = "text") private String description;
    @Column(nullable = false) private boolean active = true;
    protected ProblemTemplate() {}
    public ProblemTemplate(String title, String description) {
        update(title, description, true);
    }
    public void update(String title, String description, boolean active) {
        if (title == null || title.isBlank() || title.length() > 100 || description == null
            || description.isBlank() || description.length() > 5000)
            throw new IllegalArgumentException("Укажите название до 100 символов и текст до 5000 символов");
        this.title = title.trim();
        this.description = description.trim();
        this.active = active;
    }
    public Long getId() {
        return id;
    }
    public String getTitle() {
        return title;
    }
    public String getDescription() {
        return description;
    }
    public boolean isActive() {
        return active;
    }
}
