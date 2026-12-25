/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.studio.map;

/**
 * Turns block positions into pixels with an orthographic orbit camera. Larger depth is nearer the camera.
 */
final class OrbitProjection {
    private final Vec3 center;
    private final double cosYaw;
    private final double sinYaw;
    private final double cosPitch;
    private final double sinPitch;
    private final double pixelsPerBlock;
    private final double screenCenterX;
    private final double screenCenterY;

    /**
     * @param center     the middle of the object, drawn in the middle of the view
     * @param fittedSize the extent that fits the view at zoom 1, seen from the starting angle
     */
    OrbitProjection(Vec3 center, Vec3 fittedSize, OrbitCamera camera, int width, int height) {
        this.center = center;
        this.cosYaw = Math.cos(camera.yaw());
        this.sinYaw = Math.sin(camera.yaw());
        this.cosPitch = Math.cos(camera.pitch());
        this.sinPitch = Math.sin(camera.pitch());
        this.pixelsPerBlock = fittedPixelsPerBlock(fittedSize, camera, width, height);
        this.screenCenterX = width / 2D;
        this.screenCenterY = height / 2D;
    }

    private static double fittedPixelsPerBlock(Vec3 fittedSize, OrbitCamera camera, int width, int height) {
        double largestSize = Math.max(fittedSize.x(), Math.max(fittedSize.y(), fittedSize.z()));
        double fit = fitAtAngle(fittedSize, largestSize, OrbitCamera.START, width / (double) height);
        return camera.zoom() * fit * height / 2D / largestSize;
    }

    // How far to scale the extent down so it fits the view at the given angle; orbiting keeps the scale.
    private static double fitAtAngle(Vec3 size, double largestSize, OrbitCamera angle, double aspect) {
        double width = size.x() / largestSize;
        double height = size.y() / largestSize;
        double depth = size.z() / largestSize;
        double projectedWidth = Math.abs(Math.cos(angle.yaw())) * width + Math.abs(Math.sin(angle.yaw())) * depth;
        double projectedDepth = Math.abs(Math.sin(angle.yaw())) * width + Math.abs(Math.cos(angle.yaw())) * depth;
        double projectedHeight = Math.abs(Math.cos(angle.pitch())) * height + Math.abs(Math.sin(angle.pitch())) * projectedDepth;
        return Math.min(1D, Math.min(aspect / projectedWidth, 1D / projectedHeight));
    }

    double screenX(double x, double y, double z) {
        return screenCenterX + screenStepX(x - center.x(), z - center.z());
    }

    double screenY(double x, double y, double z) {
        return screenCenterY + screenStepY(x - center.x(), y - center.y(), z - center.z());
    }

    double depth(double x, double y, double z) {
        return depthStep(x - center.x(), y - center.y(), z - center.z());
    }

    double screenStepX(double x, double z) {
        return (cosYaw * x - sinYaw * z) * pixelsPerBlock;
    }

    double screenStepY(double x, double y, double z) {
        double towardCamera = sinYaw * x + cosYaw * z;
        return -(cosPitch * y - sinPitch * towardCamera) * pixelsPerBlock;
    }

    double depthStep(double x, double y, double z) {
        double towardCamera = sinYaw * x + cosYaw * z;
        return sinPitch * y + cosPitch * towardCamera;
    }

    boolean facesCamera(double normalX, double normalY, double normalZ) {
        return depthStep(normalX, normalY, normalZ) > 0D;
    }
}
