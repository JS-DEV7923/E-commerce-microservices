#!/bin/bash

# Replace with your actual GitHub repository URL (HTTPS or SSH)
REPO_URL="https://github.com/JS-DEV7923/E-commerce-microservices.git"

# Initialize local Git repository and set default branch to main
git init -b main

# Stage and commit existing files
git add .
git commit -m "Initial commit"

# Connect to the remote GitHub repository and push
git remote add origin "$REPO_URL"
git push -u origin main
