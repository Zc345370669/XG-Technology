#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 Field;
out vec2 tex;
out vec4 rgba;
out vec3 loc;
void main(){
    gl_Position=ProjMat*ModelViewMat*vec4(Position,1.0);
    loc=Position+vec3(Field.x,0.0,Field.y);
    tex=UV0;rgba=Color;
}
