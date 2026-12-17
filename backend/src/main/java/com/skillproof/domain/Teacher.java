package com.skillproof.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "teachers")
public class Teacher {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(length = 64)
    private String title;

    @Column(length = 128)
    private String department;

    @Column(name = "avatar_color", length = 16)
    private String avatarColor;

    @Column(name = "managed_classes", length = 512)
    private String managedClasses;

    public Teacher() {
    }

    public Teacher(String name, String title, String department, String avatarColor) {
        this.name = name;
        this.title = title;
        this.department = department;
        this.avatarColor = avatarColor;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDepartment() {
        return department;
    }

    public void setDepartment(String department) {
        this.department = department;
    }

    public String getAvatarColor() {
        return avatarColor;
    }

    public void setAvatarColor(String avatarColor) {
        this.avatarColor = avatarColor;
    }

    public String getManagedClasses() {
        return managedClasses;
    }

    public void setManagedClasses(String managedClasses) {
        this.managedClasses = managedClasses;
    }
}